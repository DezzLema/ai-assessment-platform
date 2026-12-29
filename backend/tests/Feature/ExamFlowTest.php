<?php

namespace Tests\Feature;

use App\Models\Assessment;
use App\Models\AssessmentAttempt;
use App\Models\AttemptQuestion;
use App\Models\Direction;
use App\Models\GenerationJob;
use App\Models\Material;
use App\Models\MaterialChunk;
use App\Models\Question;
use App\Models\Subject;
use App\Models\User;
use App\Services\AiAgentClient;
use App\Services\AttemptScoringService;
use Illuminate\Foundation\Http\Middleware\ValidateCsrfToken;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Http\Client\ConnectionException;
use Illuminate\Http\UploadedFile;
use Illuminate\Routing\Middleware\ThrottleRequests;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Facades\Queue;
use Illuminate\Support\Facades\Storage;
use Illuminate\Support\Str;
use Tests\TestCase;

// Контракт v2 (docs/exam-flow.md): набор вопросов, пропуски и возвраты,
// серверные сроки и баллы, статистика, роли, выгрузка.
class ExamFlowTest extends TestCase
{
    use RefreshDatabase;

    // Отключаем троттлинг и CSRF, Origin ставим как у веба
    protected function setUp(): void
    {
        parent::setUp();

        $this->withoutMiddleware(ThrottleRequests::class);
        $this->withoutMiddleware(ValidateCsrfToken::class);
        $this->withHeader('Origin', 'http://localhost:3000');
    }

    // Полный проход экзамена: пропуск, возврат, процент с сервера
    public function test_full_exam_flow_with_skip_return_and_server_percent(): void
    {
        $student = $this->createUser();
        $subject = $this->createSubject(['questions_count' => 3]);

        $this->addQuestion($subject, 'Что происходит при фотосинтезе?', [
            'Растения преобразуют энергию света',
            'Процесс происходит в хлоропластах',
        ], 2.0);

        $this->addQuestion($subject, 'Что даёт нормализация схемы?', [
            'Устраняет избыточность данных',
        ], 1.0);

        $this->addQuestion($subject, 'Что такое первичный ключ?', [
            'Уникально идентифицирует строку таблицы',
        ], 1.0);

        $start = $this->actingAs($student)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertCreated()
            ->assertJsonPath('data.status', 'in_progress')
            ->assertJsonPath('data.questionsCount', 3)
            ->assertJsonPath('data.answeredCount', 0)
            ->assertJsonPath('data.skippedCount', 0)
            ->assertJsonPath('data.currentPosition', 1)
            ->assertJsonPath('data.questions.0.position', 1)
            ->assertJsonPath('data.questions.0.status', 'not_answered')
            ->assertJsonPath('data.messages.0.role', 'assistant');

        $attemptId = $start->json('data.id');
        $this->assertNotEmpty($attemptId);
        $this->assertNotEmpty($start->json('data.expiresAt'));

        // Пропуск первого вопроса: фиксируется статусом и сдвигает позицию.
        $this->actingAs($student)
            ->patchJson("/api/attempts/{$attemptId}/questions/1", ['skip' => true])
            ->assertOk()
            ->assertJsonPath('data.question.status', 'skipped')
            ->assertJsonPath('data.answeredCount', 0)
            ->assertJsonPath('data.skippedCount', 1)
            ->assertJsonPath('data.currentPosition', 2);

        // Ответ на второй вопрос.
        $this->actingAs($student)
            ->patchJson("/api/attempts/{$attemptId}/questions/2", [
                'answer' => 'Устраняет избыточность данных.',
            ])
            ->assertOk()
            ->assertJsonPath('data.question.status', 'answered')
            ->assertJsonPath('data.question.score', 1)
            ->assertJsonPath('data.answeredCount', 1)
            ->assertJsonPath('data.currentPosition', 3);

        // Возврат к пропущенному вопросу: повторный ответ перезаписывает статус.
        $this->actingAs($student)
            ->patchJson("/api/attempts/{$attemptId}/questions/1", [
                'answer' => 'Растения преобразуют энергию света, процесс происходит в хлоропластах.',
            ])
            ->assertOk()
            ->assertJsonPath('data.question.status', 'answered')
            ->assertJsonPath('data.question.score', 2)
            ->assertJsonPath('data.answeredCount', 2)
            ->assertJsonPath('data.skippedCount', 0)
            ->assertJsonPath('data.currentPosition', 3);

        $complete = $this->actingAs($student)
            ->postJson("/api/attempts/{$attemptId}/complete")
            ->assertOk()
            ->assertJsonPath('data.status', 'graded')
            ->assertJsonPath('data.questionsCount', 3)
            ->assertJsonPath('data.answeredCount', 2)
            ->assertJsonPath('data.skippedCount', 0)
            ->assertJsonPath('data.unansweredCount', 1)
            ->assertJsonPath('data.earnedPoints', 3)
            ->assertJsonPath('data.maxPoints', 4)
            ->assertJsonPath('data.percent', 75)
            ->assertJsonPath('data.gradeCode', '4')
            ->assertJsonPath('data.needsReview', false);

        $this->assertNotNull($complete->json('data.completedAt'));

        $this->assertDatabaseHas('assessment_attempts', [
            'external_id' => $attemptId,
            'status' => 'graded',
            'earned_points' => 3,
            'max_points' => 4,
            'percent' => 75,
            'grade_code' => '4',
        ]);

        $this->assertDatabaseHas('attempt_questions', [
            'text' => 'Что такое первичный ключ?',
            'status' => AttemptQuestion::STATUS_NOT_ANSWERED,
            'score' => 0,
        ]);
    }

    // Окно теста закрыто или ещё не открыто — старт запрещён
    public function test_start_is_rejected_when_window_is_not_open_or_closed(): void
    {
        $student = $this->createUser();

        $future = $this->createSubject(['available_from' => now()->addHour()]);
        $this->addQuestion($future, 'Будущий вопрос', ['Первый пункт']);

        $this->actingAs($student)
            ->postJson("/api/subjects/{$future->id}/attempts")
            ->assertUnprocessable()
            ->assertJsonPath('code', 'window_closed');

        $past = $this->createSubject(['available_until' => now()->subHour()]);
        $this->addQuestion($past, 'Прошедший вопрос', ['Первый пункт']);

        $this->actingAs($student)
            ->postJson("/api/subjects/{$past->id}/attempts")
            ->assertUnprocessable()
            ->assertJsonPath('code', 'window_closed');

        $this->assertDatabaseCount('assessment_attempts', 0);
    }

    // Без вопросов и материала старт невозможен
    public function test_start_fails_without_questions_and_material(): void
    {
        $student = $this->createUser();
        $subject = $this->createSubject();

        $this->actingAs($student)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertUnprocessable()
            ->assertJsonPath('code', 'no_questions');
    }

    // Лимит попыток соблюдается
    public function test_attempt_limit_is_enforced(): void
    {
        $student = $this->createUser();
        $subject = $this->createSubject(['max_attempts' => 1]);
        $this->addQuestion($subject, 'Единственный вопрос', ['Пункт ответа']);

        $student->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'graded',
            'started_at' => now()->subDay(),
            'completed_at' => now()->subDay(),
            'percent' => 80,
            'grade_code' => '4',
        ]);

        $this->actingAs($student)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertUnprocessable()
            ->assertJsonPath('code', 'attempts_exhausted');

        $this->assertDatabaseCount('assessment_attempts', 1);
    }

    // Срок попытки не выходит за available_until
    public function test_expires_at_is_capped_by_available_until(): void
    {
        $student = $this->createUser();
        $until = now()->addMinutes(5)->startOfSecond();

        $subject = $this->createSubject([
            'duration_minutes' => 30,
            'available_until' => $until,
        ]);
        $this->addQuestion($subject, 'Вопрос с коротким окном', ['Ключевой пункт']);

        $response = $this->actingAs($student)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertCreated();

        $this->assertSame($until->toIso8601ZuluString(), $response->json('data.expiresAt'));
    }

    // Окно теста важнее закрытого окна предмета
    public function test_assessment_window_overrides_closed_subject_window(): void
    {
        $this->travelTo(now()->startOfSecond());

        $student = $this->createUser();
        $subject = $this->createSubject([
            'available_from' => now()->subHours(3),
            'available_until' => now()->subHour(),
        ]);
        $assessment = $this->createAssessment($subject, [
            'available_from' => now()->subMinutes(5),
            'available_until' => now()->addHours(2),
            'duration_minutes' => 30,
        ]);
        $this->addQuestion($subject, 'Вопрос нового теста', ['Ключевой пункт'], 1.0, $assessment);

        $response = $this->actingAs($student)
            ->postJson("/api/subjects/{$subject->id}/attempts", [
                'assessment_id' => $assessment->external_id,
            ])
            ->assertCreated()
            ->assertJsonPath('data.status', 'in_progress');

        // Старое окно предмета не должно обрезать срок новой попытки.
        $this->assertSame(
            now()->addMinutes(30)->toIso8601ZuluString(),
            $response->json('data.expiresAt')
        );
    }

    // Закрытое окно теста отклоняет старт при открытом предмете
    public function test_closed_assessment_window_is_rejected_even_when_subject_is_open(): void
    {
        $student = $this->createUser();
        $subject = $this->createSubject([
            'available_from' => now()->subHour(),
            'available_until' => now()->addHour(),
        ]);
        $assessment = $this->createAssessment($subject, [
            'available_from' => now()->subHours(2),
            'available_until' => now()->subHour(),
        ]);
        $this->addQuestion($subject, 'Просроченный вопрос', ['Ключевой пункт'], 1.0, $assessment);

        $this->actingAs($student)
            ->postJson("/api/subjects/{$subject->id}/attempts", [
                'assessment_id' => $assessment->external_id,
            ])
            ->assertUnprocessable()
            ->assertJsonPath('code', 'window_closed');
    }

    // Без своего окна тест берёт окно предмета
    public function test_assessment_without_window_falls_back_to_subject_window(): void
    {
        $student = $this->createUser();
        $subject = $this->createSubject([
            'available_from' => now()->subHours(2),
            'available_until' => now()->subHour(),
        ]);
        $assessment = $this->createAssessment($subject, [
            'available_from' => null,
            'available_until' => null,
        ]);
        $this->addQuestion($subject, 'Вопрос без окна', ['Ключевой пункт'], 1.0, $assessment);

        $this->actingAs($student)
            ->postJson("/api/subjects/{$subject->id}/attempts", [
                'assessment_id' => $assessment->external_id,
            ])
            ->assertUnprocessable()
            ->assertJsonPath('code', 'window_closed');
    }

    // Начало теста перекрывает срок предмета
    public function test_assessment_start_bound_overrides_subject_deadline(): void
    {
        $student = $this->createUser();
        $subject = $this->createSubject([
            'available_from' => now()->subHours(2),
            'available_until' => now()->subHour(),
        ]);
        // Задано только начало: дедлайн теста пуст, значит ограничения нет.
        $assessment = $this->createAssessment($subject, [
            'available_from' => now()->subMinutes(5),
            'available_until' => null,
        ]);
        $this->addQuestion($subject, 'Вопрос без дедлайна', ['Ключевой пункт'], 1.0, $assessment);

        $this->actingAs($student)
            ->postJson("/api/subjects/{$subject->id}/attempts", [
                'assessment_id' => $assessment->external_id,
            ])
            ->assertCreated();
    }

    // Активная попытка продолжается, а не создаётся заново
    public function test_active_attempt_is_resumed_instead_of_created(): void
    {
        $student = $this->createUser();
        $subject = $this->createSubject();
        $this->addQuestion($subject, 'Вопрос для возврата', ['Ключевой пункт']);

        $first = $this->actingAs($student)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertCreated();

        $second = $this->actingAs($student)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertOk()
            ->assertJsonPath('data.id', $first->json('data.id'));

        $this->assertSame($first->json('data.id'), $second->json('data.id'));
        $this->assertDatabaseCount('assessment_attempts', 1);
    }

    // Просроченная попытка не принимает ответы и закрывается при старте
    public function test_expired_attempt_cannot_be_answered_and_is_closed_on_next_start(): void
    {
        $student = $this->createUser();
        $subject = $this->createSubject();
        $this->addQuestion($subject, 'Вопрос с дедлайном', ['Ключевой пункт']);

        $start = $this->actingAs($student)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertCreated();

        $attemptId = $start->json('data.id');

        // Дедлайн уже прошёл: отвечать нельзя.
        AssessmentAttempt::where('external_id', $attemptId)->update([
            'expires_at' => now()->subMinute(),
        ]);

        $this->actingAs($student)
            ->patchJson("/api/attempts/{$attemptId}/questions/1", ['answer' => 'Поздний ответ'])
            ->assertUnprocessable()
            ->assertJsonPath('code', 'attempt_expired');

        // Карточка попытки фиксирует истёкший срок, а не показывает in_progress.
        $this->actingAs($student)
            ->getJson("/api/attempts/{$attemptId}")
            ->assertOk()
            ->assertJsonPath('data.status', 'expired')
            ->assertJsonPath('data.remainingSeconds', 0);

        // Новая попытка закрывает просроченную как expired.
        $this->travel(2)->minutes();

        $this->actingAs($student)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertCreated();

        $this->assertDatabaseHas('assessment_attempts', [
            'external_id' => $attemptId,
            'status' => 'expired',
        ]);
        $this->assertDatabaseCount('assessment_attempts', 2);
    }

    // Завершение после срока закрывает попытку как expired
    public function test_complete_after_deadline_closes_attempt_as_expired(): void
    {
        $student = $this->createUser();
        $subject = $this->createSubject();
        $this->addQuestion($subject, 'Вопрос к дедлайну', ['Ключевой пункт']);

        $attemptId = $this->actingAs($student)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertCreated()
            ->json('data.id');

        AssessmentAttempt::where('external_id', $attemptId)->update([
            'expires_at' => now()->subMinute(),
        ]);

        $this->actingAs($student)
            ->postJson("/api/attempts/{$attemptId}/complete")
            ->assertOk()
            ->assertJsonPath('data.status', 'expired')
            ->assertJsonPath('data.earnedPoints', 0);

        $this->assertDatabaseHas('assessment_attempts', [
            'external_id' => $attemptId,
            'status' => 'expired',
        ]);
    }

    // Студент не может отвечать в чужой попытке
    public function test_student_cannot_answer_foreign_attempt(): void
    {
        $owner = $this->createUser();
        $other = $this->createUser();
        $subject = $this->createSubject();
        $this->addQuestion($subject, 'Чужой вопрос', ['Пункт']);

        $attemptId = $this->actingAs($owner)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->json('data.id');

        $this->actingAs($other)
            ->patchJson("/api/attempts/{$attemptId}/questions/1", ['answer' => 'Ответ'])
            ->assertNotFound();

        $this->actingAs($other)
            ->getJson("/api/attempts/{$attemptId}")
            ->assertNotFound();
    }

    // Преподаватель видит чужую попытку, но отвечать в ней не может
    public function test_teacher_cannot_answer_someone_elses_attempt_but_can_view_it(): void
    {
        $owner = $this->createUser();
        $teacher = $this->createUser(User::ROLE_STAFF);
        $subject = $this->createSubject();
        $this->addQuestion($subject, 'Вопрос студента', ['Пункт']);

        $attemptId = $this->actingAs($owner)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->json('data.id');

        $this->actingAs($teacher)
            ->getJson("/api/attempts/{$attemptId}")
            ->assertOk()
            ->assertJsonPath('data.id', $attemptId);

        $this->actingAs($teacher)
            ->patchJson("/api/attempts/{$attemptId}/questions/1", ['answer' => 'Ответ'])
            ->assertForbidden();
    }

    // Статистика отдаёт оговорённый набор полей
    public function test_stats_endpoint_has_contract_shape(): void
    {
        $admin = $this->createUser(User::ROLE_ADMIN);
        $teacher = $this->createUser(User::ROLE_STAFF);
        $first = $this->createUser();
        $second = $this->createUser();
        $direction = Direction::create(['name' => 'Прикладная информатика']);
        $first->forceFill(['direction_id' => $direction->id])->save();

        $subject = $this->createSubject(['name' => 'Базы данных']);
        $other = $this->createSubject(['name' => 'Сети']);

        $this->finishedAttempt($first, $subject, 90, '5');
        $older = $this->finishedAttempt($first, $subject, 75, '4');
        $older->forceFill(['started_at' => now()->subDays(10)])->save();
        $this->finishedAttempt($second, $other, 55, '2', true);

        $response = $this->actingAs($admin)
            ->getJson('/api/admin/stats')
            ->assertOk();

        $response->assertJsonStructure([
            'data' => [
                'totals' => [
                    'attempts',
                    'students',
                    'averagePercent',
                    'gradeDistribution' => ['5', '4', '3', '2'],
                    'needsReview',
                ],
                'subjects' => [['id', 'title', 'attempts', 'averagePercent', 'students']],
                'directions' => [['id', 'title', 'attempts', 'averagePercent', 'students']],
                'students' => [['id', 'fullName', 'attempts', 'averagePercent', 'bestPercent', 'lastAttemptAt']],
            ],
        ]);

        $response
            ->assertJsonPath('data.totals.attempts', 3)
            ->assertJsonPath('data.totals.students', 2)
            ->assertJsonPath('data.totals.averagePercent', 73.3)
            ->assertJsonPath('data.totals.gradeDistribution.5', 1)
            ->assertJsonPath('data.totals.gradeDistribution.4', 1)
            ->assertJsonPath('data.totals.gradeDistribution.3', 0)
            ->assertJsonPath('data.totals.gradeDistribution.2', 1)
            ->assertJsonPath('data.totals.needsReview', 1);

        $subjects = collect($response->json('data.subjects'))->keyBy('title');
        $this->assertSame(2, $subjects['Базы данных']['attempts']);
        $this->assertSame(1, $subjects['Сети']['attempts']);
        $this->assertSame(82.5, $subjects['Базы данных']['averagePercent']);

        $students = collect($response->json('data.students'))->keyBy('id');
        $this->assertSame(2, $students[$first->external_id]['attempts']);
        $this->assertSame(90.0, (float) $students[$first->external_id]['bestPercent']);
        $this->assertNotEmpty($students[$first->external_id]['lastAttemptAt']);

        // Фильтры.
        $this->actingAs($admin)
            ->getJson("/api/admin/stats?subject_id={$subject->external_id}")
            ->assertOk()
            ->assertJsonPath('data.totals.attempts', 2);

        $this->actingAs($admin)
            ->getJson("/api/admin/stats?direction_id={$direction->external_id}")
            ->assertOk()
            ->assertJsonPath('data.totals.attempts', 2);

        $directions = collect($response->json('data.directions'))->keyBy('title');
        $this->assertSame(2, $directions['Прикладная информатика']['attempts']);
        $this->assertSame(1, $directions['Направление не указано']['attempts']);

        // Фильтр по студенту, периоду и мобильный маршрут статистики.
        $this->actingAs($admin)
            ->getJson("/api/admin/stats?student_id={$first->external_id}")
            ->assertOk()
            ->assertJsonPath('data.totals.attempts', 2)
            ->assertJsonPath('data.totals.students', 1);

        $this->actingAs($admin)
            ->getJson('/api/admin/stats?from='.now()->subDay()->toDateString())
            ->assertOk()
            ->assertJsonPath('data.totals.attempts', 2);

        $this->actingAs($admin)
            ->getJson('/api/admin/stats?to='.now()->subDays(5)->toDateString())
            ->assertOk()
            ->assertJsonPath('data.totals.attempts', 1);

        $this->actingAs($admin)
            ->getJson('/api/mobile/admin/stats?student_id='.$first->external_id)
            ->assertOk()
            ->assertJsonPath('data.totals.attempts', 2);

        $this->actingAs($first)
            ->getJson('/api/mobile/admin/stats')
            ->assertForbidden();

        $this->actingAs($teacher)
            ->getJson('/api/admin/stats')
            ->assertOk();

        $this->actingAs($first)
            ->getJson('/api/admin/stats')
            ->assertForbidden();
    }

    // CSV-выгрузка только для админа и преподавателя
    public function test_csv_export_is_available_to_managers_only(): void
    {
        $admin = $this->createUser(User::ROLE_ADMIN);
        $teacher = $this->createUser(User::ROLE_STAFF);
        $student = $this->createUser(User::ROLE_USER, ['name' => 'Иванов Иван']);
        $subject = $this->createSubject(['name' => 'Экспорт']);

        $this->finishedAttempt($student, $subject, 80, '4');

        $response = $this->actingAs($teacher)
            ->get('/api/attempts/export')
            ->assertOk();

        $this->assertStringContainsString('text/csv', $response->headers->get('content-type'));

        $disposition = (string) $response->headers->get('content-disposition');
        $this->assertStringContainsString('attachment', $disposition);
        $this->assertStringContainsString('filename=attempts-', $disposition);
        $this->assertStringContainsString('.csv', $disposition);

        $this->assertStringContainsString('Иванов Иван', $response->streamedContent());
        $this->assertStringContainsString('Экспорт', $response->streamedContent());

        $this->actingAs($student)
            ->get('/api/attempts/export')
            ->assertForbidden();
    }

    // Список попыток поддерживает фильтры и мету страниц
    public function test_attempt_list_supports_filters_and_meta(): void
    {
        $admin = $this->createUser(User::ROLE_ADMIN);
        $first = $this->createUser();
        $second = $this->createUser();
        $subject = $this->createSubject();

        $this->finishedAttempt($first, $subject, 80, '4');
        $this->finishedAttempt($second, $subject, 60, '3');

        $response = $this->actingAs($admin)
            ->getJson("/api/attempts?status=graded&subject_id={$subject->external_id}&per_page=1")
            ->assertOk()
            ->assertJsonCount(1, 'data')
            ->assertJsonPath('meta.perPage', 1)
            ->assertJsonPath('meta.total', 2)
            ->assertJsonPath('meta.lastPage', 2);

        $this->actingAs($admin)
            ->getJson('/api/attempts?user_id='.$first->external_id)
            ->assertOk()
            ->assertJsonCount(1, 'data')
            ->assertJsonPath('data.0.user.email', $first->email);

        // Студент видит только свои попытки даже с фильтром по чужому user_id.
        $this->actingAs($first)
            ->getJson('/api/attempts?user_id='.$second->external_id)
            ->assertOk()
            ->assertJsonCount(1, 'data')
            ->assertJsonPath('data.0.user_id', $first->id);
    }

    // Преподаватель правит контент, но не предметы и пользователей
    public function test_teacher_can_manage_content_but_not_subjects_or_users(): void
    {
        Storage::fake('local');

        $teacher = $this->createUser(User::ROLE_STAFF);
        $subject = $this->createSubject();
        MaterialChunk::create([
            'subject_id' => $subject->id,
            'chunk_index' => 0,
            'text' => 'Достаточный по размеру учебный фрагмент с несколькими предложениями. '
                .'Он содержит факты для генерации вопроса. Ещё одно предложение для надёжности.',
            'eligible' => true,
        ]);

        $this->actingAs($teacher)
            ->getJson('/api/admin/subjects')
            ->assertOk();

        $this->actingAs($teacher)
            ->patchJson("/api/admin/subjects/{$subject->id}", [
                'questions_count' => 7,
                'duration_minutes' => 45,
            ])
            ->assertOk()
            ->assertJsonPath('data.questions_count', 7);

        $this->mock(AiAgentClient::class, function ($mock): void {
            $mock->shouldReceive('prepareMaterial')->once()->andReturn([
                'data' => [
                    'summary' => ['chunks_count' => 1],
                    'chunks' => [[
                        'index' => 0,
                        'text' => 'Фрагмент материала для вопросов.',
                        'eligible' => true,
                        'skip_reason' => null,
                    ]],
                ],
            ]);
        });

        $this->actingAs($teacher)
            ->postJson("/api/admin/subjects/{$subject->id}/material", [
                'material' => UploadedFile::fake()->create('материал.txt', 10, 'text/plain'),
            ])
            ->assertCreated();

        // Генерация вопросов по материалу доступна преподавателю.
        $this->mock(AiAgentClient::class, function ($mock): void {
            $mock->shouldReceive('generateBatch')->once()->andReturn([
                'data' => [
                    'model' => 'mock',
                    'results' => [[
                        'questions' => [[
                            'question' => 'Сгенерированный вопрос?',
                            'points' => [
                                ['text' => 'Первый пункт ответа', 'quote' => 'Фрагмент материала'],
                                ['text' => 'Второй пункт ответа', 'quote' => 'для вопросов'],
                            ],
                        ]],
                        'skipped' => false,
                        'error' => null,
                    ]],
                ],
            ]);
        });

        // Генерация теперь фоновая: сервер сразу отвечает 202 и jobId.
        $this->actingAs($teacher)
            ->postJson("/api/mobile/admin/subjects/{$subject->external_id}/questions/generate", [
                'count' => 1,
            ])
            ->assertStatus(202)
            ->assertJsonPath('data.requested', 1)
            ->assertJsonStructure([
                'data' => ['jobId', 'status', 'requested', 'created', 'error'],
            ]);

        $this->assertDatabaseHas('questions', [
            'subject_id' => $subject->id,
            'text' => 'Сгенерированный вопрос?',
            'is_generated' => true,
        ]);

        // Создание и удаление предмета — только admin.
        $this->actingAs($teacher)
            ->postJson('/api/admin/subjects', ['name' => 'Нельзя'])
            ->assertForbidden();

        $withoutAttempts = $this->createSubject(['name' => 'Удаляемый']);
        $this->actingAs($teacher)
            ->deleteJson("/api/admin/subjects/{$withoutAttempts->id}")
            ->assertForbidden();

        // Пользователи: просмотр можно, управление — нельзя.
        $this->actingAs($teacher)
            ->getJson('/api/admin/users')
            ->assertOk();

        $student = $this->createUser();
        $this->actingAs($teacher)
            ->postJson('/api/admin/users', [
                'name' => 'Новый Пользователь',
                'email' => 'blocked-teacher@example.test',
                'password' => 'strong-password',
                'role' => User::ROLE_STAFF,
            ])
            ->assertForbidden();

        $this->actingAs($teacher)
            ->patchJson("/api/admin/users/{$student->id}", ['name' => 'Новое Имя'])
            ->assertForbidden();

        $this->actingAs($teacher)
            ->patchJson("/api/admin/users/{$student->id}/role", ['role' => User::ROLE_ADMIN])
            ->assertForbidden();

        $this->actingAs($teacher)
            ->deleteJson("/api/admin/users/{$student->id}")
            ->assertForbidden();
    }

    // Админ создаёт предмет и пользователя
    public function test_admin_can_create_subject_and_user(): void
    {
        $admin = $this->createUser(User::ROLE_ADMIN);
        $direction = Direction::create(['name' => 'Программная инженерия']);

        $this->actingAs($admin)
            ->postJson('/api/admin/subjects', [
                'name' => 'Новый предмет',
                'questions_count' => 5,
            ])
            ->assertCreated();

        $this->actingAs($admin)
            ->postJson('/api/admin/users', [
                'name' => 'Новый Студент',
                'email' => 'new-student@example.test',
                'password' => 'strong-password',
                'role' => User::ROLE_USER,
                'direction_id' => $direction->id,
            ])
            ->assertCreated();

        $created = User::where('email', 'new-student@example.test')->firstOrFail();

        $this->actingAs($admin)
            ->patchJson("/api/admin/users/{$created->id}", [
                'name' => 'Обновлённый Студент',
            ])
            ->assertOk()
            ->assertJsonPath('data.name', 'Обновлённый Студент');

        $this->assertSame('Обновлённый Студент', $created->fresh()->name);
    }

    // Кто из студентов может скачать материал
    public function test_material_download_visibility_for_students(): void
    {
        Storage::fake('local');

        $student = $this->createUser();
        $teacher = $this->createUser(User::ROLE_STAFF);

        $published = $this->createSubject(['name' => 'Опубликованный']);
        $draft = $this->createSubject(['name' => 'Черновик', 'status' => 'draft']);

        $publicMaterial = $this->materialFor($published, 'public.pdf');
        $draftMaterial = $this->materialFor($draft, 'draft.pdf');

        $this->actingAs($student)
            ->get("/api/mobile/materials/{$publicMaterial->external_id}/download")
            ->assertOk();

        $this->actingAs($student)
            ->get("/api/mobile/materials/{$draftMaterial->external_id}/download")
            ->assertNotFound();

        // Менеджеру доступны материалы и черновиков.
        $this->actingAs($teacher)
            ->get("/api/mobile/materials/{$draftMaterial->external_id}/download")
            ->assertOk();
    }

    // Пороги оценок по проценту
    public function test_grade_code_thresholds(): void
    {
        $service = app(AttemptScoringService::class);

        $this->assertSame('5', $service->gradeCode(90, 60));
        $this->assertSame('4', $service->gradeCode(75, 60));
        $this->assertSame('3', $service->gradeCode(60, 60));
        $this->assertSame('2', $service->gradeCode(59.9, 60));
        // Высокий passing_score поднимает порог «3», но не опускает «5».
        $this->assertSame('2', $service->gradeCode(80, 85));
        $this->assertSame('5', $service->gradeCode(95, 85));
    }

    // Пользователь с ролью
    private function createUser(string $role = User::ROLE_USER, array $overrides = []): User
    {
        $user = User::factory()->create($overrides);
        $user->forceFill([
            'role' => $role,
            'status' => User::STATUS_ACTIVE,
            'password' => Hash::make('secret-password'),
        ])->save();

        return $user->refresh();
    }

    // При ошибке во второй группе первая остаётся сохранённой
    public function test_generation_keeps_partial_results_when_later_group_fails(): void
    {
        config(['services.ai_agent.workers' => 1]);

        $teacher = $this->createUser(User::ROLE_STAFF);
        $subject = $this->createSubject();

        MaterialChunk::create([
            'subject_id' => $subject->id,
            'chunk_index' => 0,
            'text' => 'Фрагмент номер ноль. Нормализация устраняет избыточность данных.',
            'eligible' => true,
        ]);

        MaterialChunk::create([
            'subject_id' => $subject->id,
            'chunk_index' => 1,
            'text' => 'Фрагмент номер один. Индексирование ускоряет поиск записей.',
            'eligible' => true,
        ]);

        $calls = 0;

        $this->mock(AiAgentClient::class, function ($mock) use (&$calls): void {
            $mock->shouldReceive('generateBatch')
                ->twice()
                ->andReturnUsing(function () use (&$calls): array {
                    $calls++;

                    if ($calls === 1) {
                        return [
                            'data' => [
                                'model' => 'mock',
                                'results' => [[
                                    'questions' => [[
                                        'question' => 'Что делает нормализация?',
                                        'points' => [
                                            ['text' => 'Устраняет избыточность', 'quote' => 'Фрагмент номер ноль'],
                                            ['text' => 'Уменьшает дублирование', 'quote' => 'Нормализация устраняет'],
                                        ],
                                    ]],
                                    'skipped' => false,
                                    'error' => null,
                                ]],
                            ],
                        ];
                    }

                    throw new ConnectionException('connection lost');
                });
        });

        $this->actingAs($teacher)
            ->postJson("/api/mobile/admin/subjects/{$subject->external_id}/questions/generate", [
                'count' => 2,
            ])
            ->assertStatus(202);

        // Первая группа успела сохраниться, несмотря на ошибку второй.
        $this->assertDatabaseHas('questions', [
            'subject_id' => $subject->id,
            'text' => 'Что делает нормализация?',
        ]);

        $job = GenerationJob::firstOrFail();

        $this->assertSame(GenerationJob::STATUS_DONE, $job->status);
        $this->assertSame(1, $job->created_count);
        $this->assertStringContainsString('Часть вопросов не создана', (string) $job->error);
    }

    // Пропущенные фрагменты добираются из резерва
    public function test_generation_brings_in_extra_chunks_when_model_skips_first_ones(): void
    {
        config(['services.ai_agent.workers' => 1]);

        $teacher = $this->createUser(User::ROLE_STAFF);
        $subject = $this->createSubject();

        $texts = [
            'Фрагмент номер ноль. Нормализация устраняет избыточность данных.',
            'Фрагмент номер один. Индексирование ускоряет поиск записей.',
            'Фрагмент номер два. Кэширование снижает нагрузку на базу данных.',
        ];

        foreach ($texts as $index => $text) {
            MaterialChunk::create([
                'subject_id' => $subject->id,
                'chunk_index' => $index,
                'text' => $text,
                'eligible' => true,
            ]);
        }

        $calls = 0;

        $this->mock(AiAgentClient::class, function ($mock) use (&$calls): void {
            $mock->shouldReceive('generateBatch')
                ->times(3)
                ->andReturnUsing(function () use (&$calls): array {
                    $calls++;

                    if ($calls < 3) {
                        // Модель отказалась от первых фрагментов — вопросы не созданы.
                        return [
                            'data' => [
                                'model' => 'mock',
                                'results' => [[
                                    'questions' => [],
                                    'skipped' => true,
                                    'error' => null,
                                ]],
                            ],
                        ];
                    }

                    return [
                        'data' => [
                            'model' => 'mock',
                            'results' => [[
                                'questions' => [[
                                    'question' => 'Что делает кэширование?',
                                    'points' => [
                                        ['text' => 'Снижает нагрузку на базу', 'quote' => 'Кэширование снижает нагрузку'],
                                        ['text' => 'Кэш хранит данные', 'quote' => 'Фрагмент номер два'],
                                    ],
                                ]],
                                'skipped' => false,
                                'error' => null,
                            ]],
                        ],
                    ];
                });
        });

        $this->actingAs($teacher)
            ->postJson("/api/mobile/admin/subjects/{$subject->external_id}/questions/generate", [
                'count' => 2,
            ])
            ->assertStatus(202);

        // Первые два фрагмента ничего не дали, третий (из резерва) — дал вопрос.
        $this->assertDatabaseHas('questions', [
            'subject_id' => $subject->id,
            'text' => 'Что делает кэширование?',
        ]);

        $job = GenerationJob::firstOrFail();

        $this->assertSame(GenerationJob::STATUS_DONE, $job->status);
        $this->assertSame(1, $job->created_count);
    }

    // Задачу генерации можно отменить из админки
    public function test_generation_job_can_be_cancelled_from_admin(): void
    {
        Queue::fake();

        $staff = $this->createUser(User::ROLE_STAFF);
        $subject = $this->createSubject();

        MaterialChunk::create([
            'subject_id' => $subject->id,
            'chunk_index' => 0,
            'text' => 'Фрагмент номер ноль. Нормализация устраняет избыточность данных.',
            'eligible' => true,
        ]);

        $this->actingAs($staff)
            ->postJson("/api/mobile/admin/subjects/{$subject->external_id}/questions/generate", [
                'count' => 1,
            ])
            ->assertStatus(202);

        $job = GenerationJob::firstOrFail();
        $this->assertSame(GenerationJob::STATUS_QUEUED, $job->status);

        $this->actingAs($staff)
            ->postJson("/api/mobile/admin/questions/generate/{$job->external_id}/cancel")
            ->assertOk()
            ->assertJsonPath('data.status', GenerationJob::STATUS_CANCELLED);

        $this->assertSame(GenerationJob::STATUS_CANCELLED, $job->fresh()->status);
        $this->assertDatabaseCount('questions', 0);
    }

    // Веб открывает попытку по внутреннему id
    public function test_web_attempt_opens_by_internal_id(): void
    {
        $student = $this->createUser();
        $subject = $this->createSubject();

        $this->addQuestion($subject, 'Что даёт нормализация схемы?', [
            'Устраняет избыточность данных',
        ], 1.0);

        $attemptUuid = $this->actingAs($student)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertCreated()
            ->json('data.id');

        $internalId = AssessmentAttempt::where('external_id', $attemptUuid)->value('id');

        $this->actingAs($student)
            ->getJson("/api/attempts/{$internalId}")
            ->assertOk()
            ->assertJsonPath('data.id', $attemptUuid)
            ->assertJsonCount(1, 'data.questions');
    }

    // Предмет с настройками по умолчанию
    private function createSubject(array $overrides = []): Subject
    {
        return Subject::create(array_merge([
            'name' => 'Тестовый предмет',
            'description' => 'Описание',
            'is_active' => true,
            'status' => 'published',
            'questions_count' => 1,
            'duration_minutes' => 30,
            'shuffle_questions' => false,
            'passing_score' => 60,
            'published_at' => now(),
        ], $overrides))->refresh();
    }

    // Тест для предмета
    private function createAssessment(Subject $subject, array $overrides = []): Assessment
    {
        return $subject->assessments()->create(array_merge([
            'name' => 'Тест',
            'status' => Assessment::STATUS_PUBLISHED,
            'published_at' => now(),
            'duration_minutes' => 30,
            'questions_count' => 1,
            'timezone' => 'Europe/Samara',
            'passing_score' => 60,
            'shuffle_questions' => false,
        ], $overrides))->refresh();
    }

    // Вопрос с ключевыми пунктами для предмета
    private function addQuestion(
        Subject $subject,
        string $text,
        array $points,
        float $maxScore = 1.0,
        ?Assessment $assessment = null
    ): Question {
        /** @var Question $question */
        $question = $subject->questions()->create([
            'external_id' => (string) Str::uuid(),
            'assessment_id' => $assessment?->id,
            'text' => $text,
            'type' => 'open',
            'max_score' => $maxScore,
            'status' => 'active',
            'version' => 1,
        ]);

        foreach (array_values($points) as $index => $point) {
            $question->points()->create([
                'position' => $index + 1,
                'text' => $point,
                'quote' => null,
                'weight' => 1,
            ]);
        }

        return $question;
    }

    // Завершённая попытка с результатом
    private function finishedAttempt(
        User $user,
        Subject $subject,
        float $percent,
        string $gradeCode,
        bool $needsReview = false
    ): AssessmentAttempt {
        return $user->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'graded',
            'started_at' => now()->subHour(),
            'completed_at' => now(),
            'earned_points' => $percent / 10,
            'max_points' => 10,
            'percent' => $percent,
            'grade_code' => $gradeCode,
            'needs_review' => $needsReview,
        ]);
    }

    // Материал предмета с файлом
    private function materialFor(Subject $subject, string $name): Material
    {
        $key = "materials/{$subject->external_id}/{$name}";
        Storage::disk('local')->put($key, 'material');

        return Material::create([
            'external_id' => (string) Str::uuid(),
            'subject_id' => $subject->id,
            'uploaded_by' => $subject->created_by,
            'original_name' => $name,
            'storage_disk' => 'local',
            'storage_key' => $key,
            'mime_type' => 'application/pdf',
            'size_bytes' => 8,
            'checksum_sha256' => str_repeat('a', 64),
            'status' => 'ready',
        ]);
    }
}

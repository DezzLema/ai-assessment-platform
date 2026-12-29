<?php

namespace Tests\Feature;

use App\Models\MaterialChunk;
use App\Models\AttemptQuestion;
use App\Models\Subject;
use App\Models\User;
use App\Services\AiAgentClient;
use Illuminate\Foundation\Http\Middleware\ValidateCsrfToken;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Http\Client\ConnectionException;
use Illuminate\Routing\Middleware\ThrottleRequests;
use Illuminate\Support\Str;
use Tests\TestCase;

// Связка с ai-agent: генерация вопросов по материалу и оценка ответов
// без ключевых пунктов (docs/exam-flow.md §3).
class AiAssessmentFlowTest extends TestCase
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

    // Старт генерирует вопрос по материалу и сохраняет снимок
    public function test_start_generates_and_snapshots_question_from_material(): void
    {
        $user = User::factory()->create();
        $subject = $this->createSubject([
            'name' => 'Биология',
            'questions_count' => 1,
        ]);

        MaterialChunk::create([
            'subject_id' => $subject->id,
            'chunk_index' => 0,
            'text' => 'Учебный фрагмент о фотосинтезе.',
            'eligible' => true,
        ]);

        $this->mock(AiAgentClient::class, function ($mock): void {
            $mock->shouldReceive('generateQuestion')
                ->once()
                ->withArgs(fn (array $payload): bool => $payload['chunk'] === 'Учебный фрагмент о фотосинтезе.'
                    && $payload['existing'] === [])
                ->andReturn([
                    'data' => [
                        'status' => 'generated',
                        'model' => 'mock',
                        'question' => [
                            'question' => 'Что происходит при фотосинтезе?',
                            'points' => [
                                [
                                    'id' => 1,
                                    'text' => 'Растения преобразуют энергию света.',
                                    'quote' => 'Растения преобразуют энергию света.',
                                ],
                                [
                                    'id' => 2,
                                    'text' => 'Процесс происходит в хлоропластах.',
                                    'quote' => 'Процесс происходит в хлоропластах.',
                                ],
                            ],
                        ],
                    ],
                ]);
        });

        $response = $this->actingAs($user)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertCreated()
            ->assertJsonPath('data.status', 'in_progress')
            ->assertJsonPath('data.questionsCount', 1)
            ->assertJsonPath('data.questions.0.text', 'Что происходит при фотосинтезе?')
            ->assertJsonPath('data.questions.0.source', 'generated')
            ->assertJsonPath('data.messages.0.role', 'assistant')
            ->assertJsonPath('data.messages.0.content', 'Что происходит при фотосинтезе?');

        $attemptExternalId = $response->json('data.id');

        $this->assertDatabaseHas('assessment_attempts', [
            'external_id' => $attemptExternalId,
            'user_id' => $user->id,
            'subject_id' => $subject->id,
            'status' => 'in_progress',
        ]);

        $this->assertDatabaseHas('attempt_questions', [
            'text' => 'Что происходит при фотосинтезе?',
            'source' => 'generated',
        ]);

        // Генерированный вопрос не обязан попадать в банк
        $this->assertDatabaseCount('questions', 0);
    }

    // Без подходящих фрагментов старт падает
    public function test_start_fails_if_no_eligible_material_chunk_exists(): void
    {
        $user = User::factory()->create();
        $subject = $this->createSubject(['name' => 'Предмет без материала']);

        MaterialChunk::create([
            'subject_id' => $subject->id,
            'chunk_index' => 0,
            'text' => 'Служебный фрагмент.',
            'eligible' => false,
            'skip_reason' => 'слишком короткий',
        ]);

        $this->actingAs($user)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertUnprocessable()
            ->assertJsonPath('code', 'no_questions');

        $this->assertDatabaseCount('assessment_attempts', 0);
    }

    // Недоступный ai-agent даёт ошибку ai_unavailable
    public function test_start_returns_ai_unavailable_when_service_is_down(): void
    {
        $user = User::factory()->create();
        $subject = $this->createSubject(['name' => 'Предмет с материалом']);

        MaterialChunk::create([
            'subject_id' => $subject->id,
            'chunk_index' => 0,
            'text' => 'Достаточно длинный учебный фрагмент для генерации вопроса.',
            'eligible' => true,
        ]);

        $this->mock(AiAgentClient::class, function ($mock): void {
            $mock->shouldReceive('generateQuestion')
                ->once()
                ->andThrow(new ConnectionException('ИИ-сервис недоступен'));
        });

        $this->actingAs($user)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertStatus(503)
            ->assertJsonPath('code', 'ai_unavailable');
    }

    // Ответ без ключевых пунктов проверяет ИИ
    public function test_answer_without_points_is_graded_by_ai(): void
    {
        $user = User::factory()->create();
        $subject = $this->createSubject(['name' => 'Свободный ответ']);

        $subject->questions()->create([
            'external_id' => (string) Str::uuid(),
            'text' => 'Опишите процесс своими словами.',
            'status' => 'active',
            'max_score' => 2,
        ]);

        $this->mock(AiAgentClient::class, function ($mock): void {
            $mock->shouldReceive('gradeAnswer')
                ->once()
                ->andReturn([
                    'data' => [
                        'score' => 0.5,
                        'points' => [],
                        'comment' => 'Ответ раскрыт наполовину.',
                        'outside_material' => false,
                        'needs_review' => false,
                        'reasons' => [],
                    ],
                ]);
        });

        $attemptId = $this->actingAs($user)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertCreated()
            ->json('data.id');

        $this->actingAs($user)
            ->patchJson("/api/attempts/{$attemptId}/questions/1", [
                'answer' => 'Своими словами, но не полностью.',
            ])
            ->assertOk()
            ->assertJsonPath('data.question.score', 1)
            ->assertJsonPath('data.question.feedback', 'Ответ раскрыт наполовину.')
            ->assertJsonPath('data.needsReview', false);
    }

    // Ошибка ИИ помечает ответ на проверку, запрос не падает
    public function test_ai_failure_marks_answer_for_review_instead_of_failing_request(): void
    {
        $user = User::factory()->create();
        $subject = $this->createSubject(['name' => 'Проверка вручную']);

        $subject->questions()->create([
            'external_id' => (string) Str::uuid(),
            'text' => 'Вопрос без пунктов.',
            'status' => 'active',
            'max_score' => 1,
        ]);

        $this->mock(AiAgentClient::class, function ($mock): void {
            $mock->shouldReceive('gradeAnswer')
                ->once()
                ->andThrow(new ConnectionException('ИИ-сервис недоступен'));
        });

        $attemptId = $this->actingAs($user)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertCreated()
            ->json('data.id');

        $this->actingAs($user)
            ->patchJson("/api/attempts/{$attemptId}/questions/1", [
                'answer' => 'Ответ, который некому проверить.',
            ])
            ->assertOk()
            ->assertJsonPath('data.question.score', null)
            ->assertJsonPath('data.question.needsReview', true)
            ->assertJsonPath('data.needsReview', true);

        $this->assertStringContainsString(
            'на проверку',
            (string) $this->actingAs($user)
                ->getJson("/api/attempts/{$attemptId}")
                ->json('data.questions.0.feedback')
        );
    }

    // Повторный ответ перезаписывает прежний балл
    public function test_repeated_answer_overwrites_previous_score(): void
    {
        $user = User::factory()->create();
        $subject = $this->createSubject(['name' => 'Повторный ответ']);

        $question = $subject->questions()->create([
            'external_id' => (string) Str::uuid(),
            'text' => 'Назовите два свойства.',
            'status' => 'active',
            'max_score' => 2,
        ]);

        foreach (['Первое свойство системы', 'Второе свойство системы'] as $index => $point) {
            $question->points()->create([
                'position' => $index + 1,
                'text' => $point,
                'weight' => 1,
            ]);
        }

        $attemptId = $this->actingAs($user)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertCreated()
            ->json('data.id');

        $this->actingAs($user)
            ->patchJson("/api/attempts/{$attemptId}/questions/1", [
                'answer' => 'Первое свойство системы.',
            ])
            ->assertOk()
            ->assertJsonPath('data.question.score', 1);

        $this->actingAs($user)
            ->patchJson("/api/attempts/{$attemptId}/questions/1", [
                'answer' => 'Первое свойство системы и второе свойство системы.',
            ])
            ->assertOk()
            ->assertJsonPath('data.question.score', 2)
            ->assertJsonPath('data.answeredCount', 1);

        $this->assertDatabaseCount('attempt_questions', 1);
    }

    // Вердикты по пунктам сохраняются и возвращаются
    public function test_ai_point_verdicts_are_saved_and_returned_with_the_answer(): void
    {
        $user = User::factory()->create();
        $subject = $this->createSubject(['name' => 'Проверка по пунктам']);

        $question = $subject->questions()->create([
            'external_id' => (string) Str::uuid(),
            'text' => 'Назовите два свойства.',
            'status' => 'active',
            'max_score' => 2,
        ]);

        foreach (['Первое свойство системы', 'Второе свойство системы'] as $index => $point) {
            $question->points()->create([
                'position' => $index + 1,
                'text' => $point,
                'weight' => 1,
            ]);
        }

        $this->mock(AiAgentClient::class, function ($mock): void {
            $mock->shouldReceive('gradeAnswer')
                ->once()
                ->andReturn([
                    'data' => [
                        'score' => 0.75,
                        'points' => [
                            ['id' => 1, 'status' => 'full', 'evidence' => 'Первое свойство системы'],
                            ['id' => 2, 'status' => 'partial', 'evidence' => 'Второе свойство'],
                        ],
                        'comment' => 'Второй пункт раскрыт частично.',
                        'outside_material' => false,
                        'needs_review' => false,
                        'reasons' => [],
                    ],
                ]);
        });

        $attemptId = $this->actingAs($user)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertCreated()
            ->json('data.id');

        $this->actingAs($user)
            ->patchJson("/api/attempts/{$attemptId}/questions/1", [
                'answer' => 'Первое свойство системы и второе свойство.',
            ])
            ->assertOk()
            ->assertJsonPath('data.question.pointResults', [
                ['position' => 1, 'text' => 'Первое свойство системы', 'weight' => 1, 'status' => 'full', 'evidence' => 'Первое свойство системы'],
                ['position' => 2, 'text' => 'Второе свойство системы', 'weight' => 1, 'status' => 'partial', 'evidence' => 'Второе свойство'],
            ]);

        $stored = AttemptQuestion::query()
            ->where('text', 'Назовите два свойства.')
            ->firstOrFail()
            ->point_results;
        $this->assertSame([
            ['position' => 1, 'text' => 'Первое свойство системы', 'weight' => 1, 'status' => 'full', 'evidence' => 'Первое свойство системы'],
            ['position' => 2, 'text' => 'Второе свойство системы', 'weight' => 1, 'status' => 'partial', 'evidence' => 'Второе свойство'],
        ], $stored);

        $this->actingAs($user)
            ->getJson("/api/attempts/{$attemptId}")
            ->assertOk()
            ->assertJsonPath('data.questions.0.points.0.weight', 1)
            ->assertJsonPath('data.questions.0.pointResults.1.status', 'partial');
    }

    // Отсутствующие вердикты не выдумываются
    public function test_missing_ai_point_verdicts_are_not_invented(): void
    {
        $user = User::factory()->create();
        $subject = $this->createSubject(['name' => 'Неполный вердикт']);

        $question = $subject->questions()->create([
            'external_id' => (string) Str::uuid(),
            'text' => 'Назовите свойство.',
            'status' => 'active',
            'max_score' => 1,
        ]);
        $question->points()->create([
            'position' => 1,
            'text' => 'Свойство системы',
            'weight' => 1,
        ]);

        $this->mock(AiAgentClient::class, function ($mock): void {
            $mock->shouldReceive('gradeAnswer')
                ->once()
                ->andReturn([
                    'data' => [
                        'score' => 0.5,
                        'points' => [['id' => 1, 'status' => 'excellent', 'evidence' => 'Неизвестный статус']],
                        'comment' => 'Оценка без корректного вердикта.',
                        'outside_material' => false,
                        'needs_review' => false,
                        'reasons' => [],
                    ],
                ]);
        });

        $attemptId = $this->actingAs($user)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertCreated()
            ->json('data.id');

        $this->actingAs($user)
            ->patchJson("/api/attempts/{$attemptId}/questions/1", [
                'answer' => 'Свойство системы.',
            ])
            ->assertOk()
            ->assertJsonPath('data.question.pointResults', [
                ['position' => 1, 'text' => 'Свойство системы', 'weight' => 1, 'status' => 'none', 'evidence' => ''],
            ]);
    }

    // Фолбэк и пропуск не портят результаты по пунктам
    public function test_deterministic_fallback_and_skip_keep_point_results_honest(): void
    {
        $user = User::factory()->create();
        $subject = $this->createSubject(['name' => 'Детерминированная сверка']);

        $question = $subject->questions()->create([
            'external_id' => (string) Str::uuid(),
            'text' => 'Назовите два свойства.',
            'status' => 'active',
            'max_score' => 2,
        ]);

        foreach (['Первое свойство системы', 'Второе свойство системы'] as $index => $point) {
            $question->points()->create([
                'position' => $index + 1,
                'text' => $point,
                'weight' => 1,
            ]);
        }

        $this->mock(AiAgentClient::class, function ($mock): void {
            $mock->shouldReceive('gradeAnswer')
                ->once()
                ->andThrow(new ConnectionException('ИИ-сервис недоступен'));
        });

        $attemptId = $this->actingAs($user)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertCreated()
            ->json('data.id');

        $this->actingAs($user)
            ->patchJson("/api/attempts/{$attemptId}/questions/1", [
                'answer' => 'Первое свойство системы.',
            ])
            ->assertOk()
            ->assertJsonPath('data.question.pointResults', [
                ['position' => 1, 'text' => 'Первое свойство системы', 'weight' => 1, 'status' => 'full', 'evidence' => ''],
                ['position' => 2, 'text' => 'Второе свойство системы', 'weight' => 1, 'status' => 'none', 'evidence' => ''],
            ]);

        $this->actingAs($user)
            ->patchJson("/api/attempts/{$attemptId}/questions/1", ['skip' => true])
            ->assertOk()
            ->assertJsonPath('data.question.pointResults', [])
            ->assertJsonPath('data.question.answer', null);
    }

    /**
     * @param  array<string, mixed>  $overrides
     */
    // Предмет с настройками по умолчанию
    private function createSubject(array $overrides = []): Subject
    {
        return Subject::create(array_merge([
            'name' => 'Тестовый предмет',
            'is_active' => true,
            'status' => 'published',
            'questions_count' => 1,
            'duration_minutes' => 30,
            'shuffle_questions' => false,
            'passing_score' => 60,
            'published_at' => now(),
        ], $overrides))->refresh();
    }
}

<?php

namespace Tests\Feature;

use App\Models\AiModel;
use App\Models\AiModelSetting;
use App\Models\AuditLog;
use App\Models\AssessmentAttempt;
use App\Models\Direction;
use App\Models\Material;
use App\Models\Question;
use App\Models\Subject;
use App\Models\User;
use App\Services\AiAgentClient;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Http\UploadedFile;
use Illuminate\Routing\Middleware\ThrottleRequests;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Facades\Storage;
use Illuminate\Support\Str;
use Tests\TestCase;

// Связка Android и Laravel: действия через /api/mobile должны быть видны
// веб-админке, и наоборот.
class MobileIntegrationTest extends TestCase
{
    use RefreshDatabase;

    // Троттлинг в тестах не нужен
    protected function setUp(): void
    {
        parent::setUp();

        $this->withoutMiddleware(ThrottleRequests::class);
    }

    // Вход в мобильный API отдаёт токен и профиль
    public function test_mobile_login_returns_bearer_token_and_profile(): void
    {
        $user = $this->createUser('admin');

        $response = $this->postJson('/api/mobile/auth/login', [
            'email' => $user->email,
            'password' => 'secret-password',
            'device_name' => 'Pixel',
        ])->assertOk()
            ->assertJsonPath('data.tokenType', 'Bearer')
            ->assertJsonPath('data.user.role', 'admin');

        $token = $response->json('data.token');
        $this->assertNotEmpty($token);

        $this->withHeader('Authorization', 'Bearer '.$token)
            ->getJson('/api/mobile/me')
            ->assertOk()
            ->assertJsonPath('data.email', $user->email);
    }

    // Неверный пароль не пускает
    public function test_mobile_login_rejects_wrong_password(): void
    {
        $user = $this->createUser('student');

        $this->postJson('/api/mobile/auth/login', [
            'email' => $user->email,
            'password' => 'wrong-password',
        ])->assertStatus(401)
            ->assertJsonPath('code', 'invalid_credentials')
            ->assertJsonPath('message', 'Неверная почта или пароль.');
    }

    // Предмет из мобильного API виден в веб-админке
    public function test_subject_created_from_mobile_is_visible_in_web_admin(): void
    {
        $admin = $this->createUser('admin');
        $subjectId = (string) Str::uuid();
        $assessmentId = (string) Str::uuid();

        $this->actingAs($admin)
            ->postJson('/api/mobile/admin/subjects', [
                'id' => $subjectId,
                'assessment_id' => $assessmentId,
                'title' => 'Базы данных',
                'description' => 'Курс по БД',
                'is_active' => true,
                'status' => 'published',
                'duration_minutes' => 45,
                'questions_count' => 15,
                'available_until' => now()->addWeek()->toIso8601ZuluString(),
                'timezone' => 'Europe/Samara',
            ])
            ->assertCreated()
            ->assertJsonPath('data.id', $subjectId)
            ->assertJsonPath('data.assessmentId', $assessmentId)
            ->assertJsonPath('data.questionsCount', 15);

        // Веб-админка читает ту же таблицу.
        $this->actingAs($admin)
            ->getJson('/api/admin/subjects')
            ->assertOk()
            ->assertJsonFragment(['name' => 'Базы данных'])
            ->assertJsonFragment(['questions_count' => 15]);
    }

    // Пользователь из мобильного API виден в веб-админке
    public function test_user_created_from_mobile_is_visible_in_web_admin(): void
    {
        $admin = $this->createUser('admin');
        $direction = $this->createDirection();
        $userId = (string) Str::uuid();

        $this->actingAs($admin)
            ->postJson('/api/mobile/admin/users', [
                'id' => $userId,
                'full_name' => 'Иванов Иван Иванович',
                'email' => 'ivanov@example.test',
                'password' => 'student-password',
                'role' => 'student',
                'direction_id' => $direction->external_id,
            ])
            ->assertCreated()
            ->assertJsonPath('data.id', $userId)
            ->assertJsonPath('data.role', 'student');

        $this->actingAs($admin)
            ->getJson('/api/admin/users')
            ->assertOk()
            ->assertJsonFragment(['email' => 'ivanov@example.test'])
            ->assertJsonFragment(['name' => 'Иванов Иван Иванович']);

        $student = User::where('email', 'ivanov@example.test')->firstOrFail();
        $this->assertSame(User::ROLE_USER, $student->role);
        $this->assertNotNull($student->email_verified_at);
    }

    // Админ меняет роль, имя и направление мобильного пользователя
    public function test_admin_updates_mobile_user_role_name_and_direction(): void
    {
        $admin = $this->createUser('admin');
        $student = $this->createUser('student');
        $direction = $this->createDirection();

        $this->actingAs($admin)
            ->patchJson("/api/mobile/admin/users/{$student->external_id}", [
                'full_name' => '  Петрова Анна Сергеевна  ',
                'role' => 'teacher',
                'direction_id' => $direction->external_id,
            ])
            ->assertOk()
            ->assertJsonPath('data.id', $student->external_id)
            ->assertJsonPath('data.fullName', 'Петрова Анна Сергеевна')
            ->assertJsonPath('data.role', 'teacher')
            ->assertJsonPath('data.directionId', $direction->external_id);

        $this->assertDatabaseHas('users', [
            'id' => $student->id,
            'name' => 'Петрова Анна Сергеевна',
            'role' => User::ROLE_STAFF,
            'direction_id' => $direction->id,
        ]);
        $this->assertDatabaseHas('audit_logs', [
            'action' => 'mobile.user.updated',
            'entity_type' => 'user',
            'entity_id' => $student->external_id,
        ]);

        // Роль, изменённая через мобильный API, видна веб-админке
        $this->actingAs($admin)
            ->getJson('/api/admin/users')
            ->assertOk()
            ->assertJsonFragment(['email' => $student->email, 'role' => User::ROLE_STAFF]);

        $this->actingAs($admin)
            ->patchJson("/api/mobile/admin/users/{$student->external_id}", ['role' => 'student'])
            ->assertOk()
            ->assertJsonPath('data.role', 'student');
    }

    // Смена роли проверяется по правам и валидации
    public function test_role_update_validation_and_authorization(): void
    {
        $admin = $this->createUser('admin');
        $student = $this->createUser('student');
        $otherAdmin = $this->createUser('admin');

        $this->actingAs($admin)
            ->patchJson("/api/mobile/admin/users/{$student->external_id}", ['role' => 'owner'])
            ->assertStatus(422)
            ->assertJsonPath('details.errors.role.0', 'Выбранное значение поля «роль» недопустимо.');

        $this->actingAs($admin)
            ->patchJson('/api/mobile/admin/users/00000000-0000-0000-0000-000000000000', ['role' => 'teacher'])
            ->assertNotFound();

        $this->actingAs($student)
            ->patchJson("/api/mobile/admin/users/{$otherAdmin->external_id}", ['role' => 'student'])
            ->assertForbidden();

        $this->actingAs($admin)
            ->patchJson("/api/mobile/admin/users/{$admin->external_id}", ['role' => 'teacher'])
            ->assertStatus(422)
            ->assertJsonPath('details.errors.role.0', 'Нельзя изменить собственную роль.');
    }

    // Свою роль через мобильный API не поменять
    public function test_admin_cannot_change_own_role_through_mobile_api(): void
    {
        $admin = $this->createUser('admin');

        $this->actingAs($admin)
            ->patchJson("/api/mobile/admin/users/{$admin->external_id}", ['role' => 'teacher'])
            ->assertStatus(422)
            ->assertJsonPath('details.errors.role.0', 'Нельзя изменить собственную роль.');

        $this->assertDatabaseHas('users', ['id' => $admin->id, 'role' => User::ROLE_ADMIN]);
    }

    // Банк вопросов и bootstrap общие для веба и мобилки
    public function test_question_bank_and_bootstrap_are_shared(): void
    {
        $admin = $this->createUser('admin');
        $student = $this->createUser('student');
        $subject = $this->createSubject($admin);

        $questionId = (string) Str::uuid();

        $this->actingAs($admin)
            ->postJson("/api/mobile/admin/subjects/{$subject->external_id}/questions", [
                'id' => $questionId,
                'text' => 'Что такое нормальная форма?',
                'max_score' => 2,
                'points' => [
                    ['text' => 'Определение', 'quote' => 'цитата', 'weight' => 1],
                    ['text' => 'Пример', 'quote' => null, 'weight' => 0.5],
                ],
            ])
            ->assertCreated()
            ->assertJsonPath('data.id', $questionId)
            ->assertJsonCount(2, 'data.points');

        $this->actingAs($student)
            ->getJson('/api/mobile/bootstrap')
            ->assertOk()
            ->assertJsonFragment(['id' => $subject->external_id])
            ->assertJsonFragment(['text' => 'Что такое нормальная форма?'])
            ->assertJsonFragment(['id' => $questionId]);

        $this->assertDatabaseHas('questions', [
            'external_id' => $questionId,
            'subject_id' => $subject->id,
        ]);
        $this->assertDatabaseCount('question_points', 2);
    }

    // Студенту админские методы закрыты
    public function test_student_cannot_use_admin_endpoints(): void
    {
        $student = $this->createUser('student');

        $this->actingAs($student)
            ->getJson('/api/mobile/admin/users')
            ->assertForbidden();

        $this->actingAs($student)
            ->postJson('/api/mobile/admin/subjects', [
                'title' => 'Нельзя',
            ])
            ->assertForbidden();
    }

    // Попытка с диалогом из Android видна преподавателю
    public function test_android_attempt_with_dialog_is_visible_to_staff(): void
    {
        $admin = $this->createUser('admin');
        $student = $this->createUser('student');
        $subject = $this->createSubject($admin);
        $attemptId = (string) Str::uuid();

        $this->mock(AiAgentClient::class, function ($mock): void {
            $mock->shouldReceive('gradeAnswer')
                ->once()
                ->andReturn([
                    'data' => [
                        'score' => 0.8,
                        'points' => [],
                        'comment' => 'Ответ зачтён частично.',
                        'outside_material' => false,
                        'needs_review' => false,
                        'reasons' => [],
                    ],
                ]);
        });

        $this->actingAs($student)
            ->postJson('/api/mobile/attempts', [
                'id' => $attemptId,
                'subject_id' => $subject->external_id,
                'assessment_id' => $subject->assessment_external_id,
                'attempt_number' => 1,
                'status' => 'graded',
                'started_at' => now()->subMinutes(20)->toIso8601ZuluString(),
                'expires_at' => now()->addMinutes(10)->toIso8601ZuluString(),
                'submitted_at' => now()->toIso8601ZuluString(),
                'finished_at' => now()->toIso8601ZuluString(),
                'duration_seconds' => 1200,
                'earned_points' => 8,
                'max_points' => 10,
                'percent' => 80,
                'grade_code' => '4',
                'needs_review' => false,
                'result' => [
                    'questions' => [
                        ['position' => 1, 'text' => 'Вопрос', 'score' => 8, 'maxScore' => 10],
                    ],
                ],
                'messages' => [
                    [
                        'id' => (string) Str::uuid(),
                        'sequence' => 1,
                        'role' => 'assistant',
                        'message_type' => 'question',
                        'content' => 'Вопрос',
                    ],
                    [
                        'id' => (string) Str::uuid(),
                        'sequence' => 2,
                        'role' => 'user',
                        'message_type' => 'answer',
                        'content' => 'Ответ студента',
                    ],
                ],
            ])
            ->assertCreated()
            ->assertJsonPath('data.id', $attemptId)
            ->assertJsonPath('data.percent', 80)
            ->assertJsonPath('data.gradeCode', '4')
            ->assertJsonCount(2, 'data.messages');

        $this->actingAs($admin)
            ->getJson('/api/mobile/attempts')
            ->assertOk()
            ->assertJsonFragment(['id' => $attemptId]);

        $this->actingAs($admin)
            ->getJson("/api/mobile/attempts/{$attemptId}")
            ->assertOk()
            ->assertJsonPath('data.messages.1.content', 'Ответ студента')
            ->assertJsonPath('data.source', 'android');

        // Веб-админка видит попытку в общем списке.
        $this->actingAs($admin)
            ->getJson('/api/attempts')
            ->assertOk()
            ->assertJsonFragment(['external_id' => $attemptId]);
    }

    // Пользователь из веба виден на Android
    public function test_user_created_in_web_is_visible_on_android(): void
    {
        $admin = $this->createUser('admin');

        $this->actingAs($admin)
            ->postJson('/api/admin/users', [
                'name' => 'Веб-пользователь',
                'email' => 'web-user@example.test',
                'password' => 'strong-password',
                'role' => User::ROLE_STAFF,
            ])
            ->assertCreated();

        $this->actingAs($admin)
            ->getJson('/api/mobile/admin/users')
            ->assertOk()
            ->assertJsonFragment(['email' => 'web-user@example.test'])
            ->assertJsonFragment(['role' => 'teacher']);
    }

    // Сообщение о пропуске может быть пустым
    public function test_skipped_answer_message_can_be_empty(): void
    {
        $student = $this->createUser('student');
        $admin = $this->createUser('admin');
        $subject = $this->createSubject($admin);
        $attemptId = (string) Str::uuid();

        $this->actingAs($student)
            ->postJson('/api/mobile/attempts', [
                'id' => $attemptId,
                'subject_id' => $subject->external_id,
                'status' => 'graded',
                'started_at' => now()->subMinutes(10)->toIso8601ZuluString(),
                'expires_at' => now()->addMinutes(10)->toIso8601ZuluString(),
                'finished_at' => now()->toIso8601ZuluString(),
                'percent' => 0,
                'messages' => [
                    [
                        'sequence' => 1,
                        'role' => 'user',
                        'message_type' => 'answer',
                        'content' => '',
                    ],
                ],
            ])
            ->assertCreated()
            ->assertJsonPath('data.messages.0.content', '');
    }

    // Повторная загрузка попытки не создаёт дублей
    public function test_android_attempt_upload_is_idempotent(): void
    {
        $student = $this->createUser('student');
        $admin = $this->createUser('admin');
        $subject = $this->createSubject($admin);
        $attemptId = (string) Str::uuid();

        $payload = [
            'id' => $attemptId,
            'subject_id' => $subject->external_id,
            'status' => 'graded',
            'started_at' => now()->subMinutes(10)->toIso8601ZuluString(),
            'expires_at' => now()->addMinutes(10)->toIso8601ZuluString(),
            'finished_at' => now()->toIso8601ZuluString(),
            'percent' => 75,
            'messages' => [
                [
                    'sequence' => 1,
                    'role' => 'assistant',
                    'message_type' => 'question',
                    'content' => 'Вопрос',
                ],
            ],
        ];

        $this->actingAs($student)->postJson('/api/mobile/attempts', $payload)->assertCreated();
        $this->actingAs($student)->postJson('/api/mobile/attempts', $payload)->assertOk();

        $this->assertDatabaseCount('assessment_attempts', 1);
        $this->assertDatabaseCount('attempt_messages', 1);
    }

    // Загрузка и скачивание материала
    public function test_material_upload_and_download(): void
    {
        Storage::fake('local');

        $admin = $this->createUser('admin');
        $subject = $this->createSubject($admin);
        $materialId = (string) Str::uuid();
        $file = UploadedFile::fake()->create('lecture.txt', 5, 'text/plain');

        $this->actingAs($admin)
            ->postJson(
                "/api/mobile/admin/subjects/{$subject->external_id}/materials",
                [
                    'id' => $materialId,
                    'file' => $file,
                    'checksum_sha256' => hash('sha256', $file->getContent()),
                ]
            )
            ->assertCreated()
            ->assertJsonPath('data.id', $materialId)
            ->assertJsonPath('data.originalName', 'lecture.txt');

        $this->assertDatabaseHas('materials', [
            'external_id' => $materialId,
            'subject_id' => $subject->id,
        ]);

        $this->actingAs($admin)
            ->getJson("/api/mobile/admin/subjects/{$subject->external_id}/materials")
            ->assertOk()
            ->assertJsonCount(1, 'data');

        $this->actingAs($admin)
            ->get("/api/mobile/materials/{$materialId}/download")
            ->assertOk();
    }

    // Настройки ИИ общие с вебом, API промптов убран
    public function test_ai_settings_are_shared_with_web_and_prompt_api_is_gone(): void
    {
        $admin = $this->createUser('admin');
        $this->seedAiModelsForTest();

        $this->actingAs($admin)
            ->patchJson('/api/mobile/ai/settings', [
                'purpose' => 'evaluation',
                'model_code' => 'cloud-evaluator',
            ])
            ->assertOk()
            ->assertJsonPath('data.modelCode', 'cloud-evaluator');

        $this->actingAs($admin)
            ->getJson('/api/mobile/ai')
            ->assertOk()
            ->assertJsonPath('data.prompts', []);

        $this->actingAs($admin)
            ->putJson('/api/mobile/ai/prompts/answer_evaluation', ['body' => 'Нельзя менять'])
            ->assertNotFound();

        $this->assertSame(
            'cloud-evaluator',
            AiModelSetting::where('purpose', 'evaluation')->where('is_active', true)->value('model_code')
        );

        // В аудите лежит код модели, а не UUID: колонка entity_id — строка.
        $this->assertSame(
            'cloud-evaluator',
            AuditLog::where('action', 'mobile.ai.model_selected')->value('entity_id')
        );
    }

    // Регистрация с отладочным кодом
    public function test_mobile_registration_with_debug_code(): void
    {
        config(['mobile.debug_verification_codes' => true]);
        $direction = $this->createDirection();

        $response = $this->postJson('/api/mobile/auth/register/request-code', [
            'email' => 'new-student@example.test',
        ])->assertOk();

        $code = $response->json('debugCode');
        $this->assertNotEmpty($code);

        $this->postJson('/api/mobile/auth/register/verify', [
            'full_name' => 'Новый Студент',
            'email' => 'new-student@example.test',
            'code' => $code,
            'password' => 'strong-password',
            'password_confirmation' => 'strong-password',
            'consent' => true,
            'direction_id' => $direction->external_id,
        ])
            ->assertCreated()
            ->assertJsonPath('data.user.role', 'student');

        $this->assertDatabaseHas('users', [
            'email' => 'new-student@example.test',
            'role' => User::ROLE_USER,
        ]);
    }

    // Направления доступны до входа и отдают UUID
    public function test_directions_are_available_before_login_and_use_uuid_ids(): void
    {
        $direction = $this->createDirection();

        // Регистрация открывается до входа, а direction_id в мобильном API — UUID,
        // поэтому справочник отдаёт UUID, а не числовой id веб-маршрута
        $this->getJson('/api/mobile/directions')
            ->assertOk()
            ->assertJsonPath('data.0.id', $direction->external_id)
            ->assertJsonPath('data.0.code', '09.03.01')
            ->assertJsonPath('data.0.title', $direction->name);
    }

    // Студент видит вопросы и материалы опубликованного предмета
    public function test_student_sees_questions_and_materials_of_published_subject(): void
    {
        $student = $this->createUser('student');
        $subject = Subject::create([
            'name' => 'Опубликованный предмет',
            'is_active' => true,
            'status' => 'published',
        ]);

        $subject->questions()->create([
            'external_id' => (string) Str::uuid(),
            'text' => 'Вопрос для студента',
            'status' => 'active',
        ]);

        $material = Material::create([
            'external_id' => (string) Str::uuid(),
            'subject_id' => $subject->id,
            'uploaded_by' => $student->id,
            'original_name' => 'лекция.pdf',
            'storage_disk' => 'local',
            'storage_key' => 'materials/test/лекция.pdf',
            'mime_type' => 'application/pdf',
            'size_bytes' => 1024,
            'checksum_sha256' => str_repeat('a', 64),
            'status' => 'ready',
        ]);

        $token = $this->postJson('/api/mobile/auth/login', [
            'email' => $student->email,
            'password' => 'secret-password',
            'device_name' => 'iPhone',
        ])->json('data.token');

        $this->withHeader('Authorization', 'Bearer '.$token)
            ->getJson("/api/mobile/subjects/{$subject->external_id}/questions")
            ->assertOk()
            ->assertJsonCount(1, 'data')
            ->assertJsonPath('data.0.text', 'Вопрос для студента');

        $this->withHeader('Authorization', 'Bearer '.$token)
            ->getJson("/api/mobile/subjects/{$subject->external_id}/materials")
            ->assertOk()
            ->assertJsonCount(1, 'data')
            ->assertJsonPath('data.0.id', $material->external_id)
            ->assertJsonPath('data.0.originalName', 'лекция.pdf');

        // Веб-каталог отдаёт числовой id — материалы должны открываться и по нему.
        $this->withHeader('Authorization', 'Bearer '.$token)
            ->getJson("/api/mobile/subjects/{$subject->id}/materials")
            ->assertOk()
            ->assertJsonCount(1, 'data');

        // Черновик студенту недоступен — как и в каталоге предметов.
        $draft = Subject::create([
            'name' => 'Черновик',
            'is_active' => true,
            'status' => 'draft',
        ]);

        $this->withHeader('Authorization', 'Bearer '.$token)
            ->getJson("/api/mobile/subjects/{$draft->external_id}/questions")
            ->assertNotFound();

        $this->withHeader('Authorization', 'Bearer '.$token)
            ->getJson("/api/mobile/subjects/{$draft->external_id}/materials")
            ->assertNotFound();
    }

    // Источник попытки сохраняется, фильтр по предмету работает
    public function test_attempt_source_is_stored_and_attempts_can_be_filtered_by_subject(): void
    {
        $student = $this->createUser('student');

        $subject = Subject::create([
            'name' => 'Предмет с попыткой',
            'is_active' => true,
            'status' => 'published',
        ]);

        $other = Subject::create([
            'name' => 'Другой предмет',
            'is_active' => true,
            'status' => 'published',
        ]);

        $token = $this->postJson('/api/mobile/auth/login', [
            'email' => $student->email,
            'password' => 'secret-password',
            'device_name' => 'iPhone',
        ])->json('data.token');

        $attemptId = (string) Str::uuid();

        $this->withHeader('Authorization', 'Bearer '.$token)
            ->postJson('/api/mobile/attempts', [
                'id' => $attemptId,
                'subject_id' => $subject->external_id,
                'status' => 'submitted',
                'source' => 'ios',
                'started_at' => now()->subMinutes(20)->toIso8601ZuluString(),
                'expires_at' => now()->addMinutes(10)->toIso8601ZuluString(),
                'submitted_at' => now()->toIso8601ZuluString(),
            ])
            ->assertCreated()
            ->assertJsonPath('data.id', $attemptId)
            ->assertJsonPath('data.source', 'ios');

        $this->assertDatabaseHas('assessment_attempts', [
            'external_id' => $attemptId,
            'source' => 'ios',
        ]);

        $this->withHeader('Authorization', 'Bearer '.$token)
            ->getJson("/api/mobile/attempts?subject_id={$subject->external_id}")
            ->assertOk()
            ->assertJsonCount(1, 'data')
            ->assertJsonPath('data.0.id', $attemptId);

        $this->withHeader('Authorization', 'Bearer '.$token)
            ->getJson("/api/mobile/attempts?subject_id={$other->external_id}")
            ->assertOk()
            ->assertJsonCount(0, 'data');
    }

    // Мобильный экзамен берёт вопросы и баллы с сервера
    public function test_mobile_server_exam_flow_uses_server_questions_and_scores(): void
    {
        $admin = $this->createUser('admin');
        $student = $this->createUser('student');
        $subject = $this->createSubject($admin);

        $this->createBankQuestion($subject, 'Что такое нормализация?', [
            'Устраняет избыточность данных',
            'Приводит схему к нормальным формам',
        ], 2.0);

        $token = $this->loginToken($student);

        $start = $this->withHeader('Authorization', 'Bearer '.$token)
            ->postJson('/api/mobile/attempts/start', [
                'subject_id' => $subject->external_id,
            ])
            ->assertCreated()
            ->assertJsonPath('data.status', 'in_progress')
            ->assertJsonPath('data.questionsCount', 1)
            ->assertJsonPath('data.questions.0.position', 1);

        $attemptId = $start->json('data.id');
        $this->assertNotEmpty($start->json('data.messages.0.content'));

        // Пропуск и возврат работают так же, как в веб-API.
        $this->withHeader('Authorization', 'Bearer '.$token)
            ->patchJson("/api/mobile/attempts/{$attemptId}/questions/1", ['skip' => true])
            ->assertOk()
            ->assertJsonPath('data.question.status', 'skipped')
            ->assertJsonPath('data.skippedCount', 1);

        $this->withHeader('Authorization', 'Bearer '.$token)
            ->patchJson("/api/mobile/attempts/{$attemptId}/questions/1", [
                'answer' => 'Устраняет избыточность данных и приводит схему к нормальным формам.',
            ])
            ->assertOk()
            ->assertJsonPath('data.question.score', 2)
            ->assertJsonPath('data.skippedCount', 0)
            ->assertJsonPath('data.answeredCount', 1);

        $show = $this->withHeader('Authorization', 'Bearer '.$token)
            ->getJson("/api/mobile/attempts/{$attemptId}")
            ->assertOk()
            ->assertJsonPath('data.answeredCount', 1)
            ->assertJsonPath('data.questions.0.status', 'answered');

        $this->assertGreaterThan(0, (int) $show->json('data.remainingSeconds'));

        $this->withHeader('Authorization', 'Bearer '.$token)
            ->getJson("/api/mobile/attempts/{$attemptId}/messages")
            ->assertOk()
            ->assertJsonPath('data.0.role', 'assistant');

        $this->withHeader('Authorization', 'Bearer '.$token)
            ->postJson("/api/mobile/attempts/{$attemptId}/complete")
            ->assertOk()
            ->assertJsonPath('data.status', 'graded')
            ->assertJsonPath('data.earnedPoints', 2)
            ->assertJsonPath('data.percent', 100)
            ->assertJsonPath('data.gradeCode', '5');

        $this->assertDatabaseHas('assessment_attempts', [
            'external_id' => $attemptId,
            'status' => 'graded',
            'percent' => 100,
        ]);
    }

    // Клиентские баллы при новой проверке игнорируются
    public function test_mobile_snapshot_regrade_ignores_client_scores(): void
    {
        $admin = $this->createUser('admin');
        $student = $this->createUser('student');
        $subject = $this->createSubject($admin);
        $token = $this->loginToken($student);
        $attemptId = (string) Str::uuid();

        $payload = [
            'id' => $attemptId,
            'subject_id' => $subject->external_id,
            'status' => 'graded',
            'started_at' => now()->subMinutes(20)->toIso8601ZuluString(),
            'expires_at' => now()->addMinutes(10)->toIso8601ZuluString(),
            'finished_at' => now()->toIso8601ZuluString(),
            // Клиентские цифры заведомо ложные — сервер обязан их игнорировать.
            'earned_points' => 999,
            'max_points' => 1,
            'percent' => 100,
            'grade_code' => '5',
            'questions' => [[
                'position' => 1,
                'text' => 'Назовите свойство ключа.',
                'max_score' => 1,
                'points' => [[
                    'text' => 'Уникально идентифицирует строку таблицы',
                    'weight' => 1,
                ]],
                'answer' => 'совершенно другой ответ',
            ]],
        ];

        $this->withHeader('Authorization', 'Bearer '.$token)
            ->postJson('/api/mobile/attempts', $payload)
            ->assertCreated()
            ->assertJsonPath('data.id', $attemptId)
            ->assertJsonPath('data.percent', 0)
            ->assertJsonPath('data.earnedPoints', 0)
            ->assertJsonPath('data.maxPoints', 1)
            ->assertJsonPath('data.gradeCode', '2');

        $attempt = User::query()->whereKey($student->id)->firstOrFail()
            ->assessmentAttempts()
            ->where('external_id', $attemptId)
            ->firstOrFail();

        $this->assertDatabaseHas('attempt_questions', [
            'assessment_attempt_id' => $attempt->id,
            'source' => 'client',
            'status' => 'answered',
            'score' => 0,
        ]);

        // Идемпотентность: повторная отправка не создаёт дублей и не меняет цифры.
        $this->withHeader('Authorization', 'Bearer '.$token)
            ->postJson('/api/mobile/attempts', $payload)
            ->assertOk()
            ->assertJsonPath('data.percent', 0);

        $this->assertDatabaseCount('attempt_questions', 1);
    }

    // Попытки фильтруются по пользователю
    public function test_mobile_attempts_can_be_filtered_by_user(): void
    {
        $admin = $this->createUser('admin');
        $first = $this->createUser('student');
        $second = $this->createUser('student');
        $subject = $this->createSubject($admin);

        $firstAttempt = $this->createStoredAttempt($first, $subject);
        $this->createStoredAttempt($second, $subject);

        $this->actingAs($admin)
            ->getJson("/api/mobile/attempts?user_id={$first->external_id}")
            ->assertOk()
            ->assertJsonCount(1, 'data')
            ->assertJsonPath('data.0.id', $firstAttempt->external_id);

        // Студент не может подсмотреть чужие попытки через фильтр.
        $this->actingAs($first)
            ->getJson("/api/mobile/attempts?user_id={$second->external_id}")
            ->assertOk()
            ->assertJsonCount(1, 'data')
            ->assertJsonPath('data.0.id', $firstAttempt->external_id);
    }

    // Удаление попытки зависит от роли
    public function test_attempt_delete_rules_follow_roles(): void
    {
        $admin = $this->createUser('admin');
        $teacher = $this->createUser('teacher');
        $student = $this->createUser('student');
        $subject = $this->createSubject($admin);

        $graded = $this->createStoredAttempt($student, $subject, 'graded');

        $this->actingAs($teacher)
            ->deleteJson("/api/mobile/attempts/{$graded->external_id}")
            ->assertForbidden();

        $this->actingAs($student)
            ->deleteJson("/api/mobile/attempts/{$graded->external_id}")
            ->assertUnprocessable();

        $this->actingAs($admin)
            ->deleteJson("/api/mobile/attempts/{$graded->external_id}")
            ->assertOk();

        $inProgress = $this->createStoredAttempt($student, $subject, 'in_progress');

        $this->actingAs($student)
            ->deleteJson("/api/mobile/attempts/{$inProgress->external_id}")
            ->assertOk();

        $this->assertDatabaseCount('assessment_attempts', 0);
    }

    // Форма ответа веба и мобилки совпадает
    public function test_web_and_mobile_attempt_payload_shapes_match(): void
    {
        $admin = $this->createUser('admin');
        $student = $this->createUser('student');
        $subject = $this->createSubject($admin);
        $this->createBankQuestion($subject, 'Вопрос для сверки форм', ['Ключевой пункт'], 1.0);

        $attemptId = $this->actingAs($student)
            ->postJson("/api/subjects/{$subject->id}/attempts")
            ->assertCreated()
            ->json('data.id');

        $web = $this->actingAs($student)
            ->getJson("/api/attempts/{$attemptId}")
            ->assertOk()
            ->json('data');

        $mobile = $this->actingAs($student)
            ->getJson("/api/mobile/attempts/{$attemptId}")
            ->assertOk()
            ->json('data');

        $this->assertSame(array_keys($web), array_keys($mobile));
        $this->assertSame(array_keys($web['questions'][0]), array_keys($mobile['questions'][0]));
        $this->assertSame($web['id'], $mobile['id']);
    }

    // Студент не запускает генерацию вопросов
    public function test_student_cannot_generate_questions(): void
    {
        $admin = $this->createUser('admin');
        $student = $this->createUser('student');
        $subject = $this->createSubject($admin);

        $this->actingAs($student)
            ->postJson("/api/mobile/admin/subjects/{$subject->external_id}/questions/generate", [
                'count' => 2,
            ])
            ->assertForbidden();
    }

    // Токен для входа в мобильный API
    private function loginToken(User $user): string
    {
        return $this->postJson('/api/mobile/auth/login', [
            'email' => $user->email,
            'password' => 'secret-password',
            'device_name' => 'Pixel',
        ])->json('data.token');
    }

    // Вопрос в банке предмета
    private function createBankQuestion(
        Subject $subject,
        string $text,
        array $points,
        float $maxScore = 1.0
    ): Question {
        $question = $subject->questions()->create([
            'external_id' => (string) Str::uuid(),
            'text' => $text,
            'status' => 'active',
            'max_score' => $maxScore,
        ]);

        foreach (array_values($points) as $index => $point) {
            $question->points()->create([
                'position' => $index + 1,
                'text' => $point,
                'weight' => 1,
            ]);
        }

        return $question;
    }

    // Уже сохранённая попытка
    private function createStoredAttempt(
        User $user,
        Subject $subject,
        string $status = 'graded'
    ): AssessmentAttempt {
        return $user->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => $status,
            'started_at' => now()->subMinutes(10),
            'completed_at' => $status === 'graded' ? now() : null,
            'percent' => $status === 'graded' ? 60 : null,
            'grade_code' => $status === 'graded' ? '3' : null,
        ]);
    }

    // Пользователь с мобильной ролью
    private function createUser(string $mobileRole): User
    {
        $role = User::roleFromMobile($mobileRole);

        $user = User::factory()->create([
            'password' => Hash::make('secret-password'),
        ]);
        $user->forceFill([
            'role' => $role,
            'status' => User::STATUS_ACTIVE,
        ])->save();

        return $user->refresh();
    }

    // Направление с фиксированным кодом
    private function createDirection(): Direction
    {
        // На тестовой БД могут оставаться направления из сидера/прошлых
        // прогонов: код уникален, поэтому переиспользуем существующее.
        return Direction::firstOrCreate(
            ['code' => '09.03.01'],
            [
                'name' => '09.03.01 Информатика и вычислительная техника',
                'sort_order' => 0,
                'is_active' => true,
            ]
        );
    }

    // Опубликованный предмет
    private function createSubject(User $author): Subject
    {
        return Subject::create([
            'name' => 'Тестовый предмет',
            'description' => 'Описание',
            'is_active' => true,
            'status' => 'published',
            'questions_count' => 5,
            'duration_minutes' => 30,
            'created_by' => $author->id,
            'published_at' => now(),
        ])->refresh();
    }

    // Модели и настройки для раздела ИИ
    private function seedAiModelsForTest(): void
    {
        foreach (['cloud-generator' => 'generation', 'cloud-evaluator' => 'evaluation'] as $code => $purpose) {
            AiModel::create([
                'code' => $code,
                'provider' => 'internal',
                'model_key' => 'qwen3.7-plus',
                'display_name' => $code,
                'capabilities' => [$purpose => true],
                'default_parameters' => [],
                'is_active' => true,
            ]);
        }

        AiModelSetting::create([
            'purpose' => 'evaluation',
            'model_code' => 'cloud-evaluator',
            'parameters' => [],
            'is_active' => true,
        ]);
    }
}

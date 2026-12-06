<?php

namespace Tests\Feature;

use App\Models\AiModel;
use App\Models\AiModelSetting;
use App\Models\Direction;
use App\Models\Material;
use App\Models\PromptTemplate;
use App\Models\Subject;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Http\UploadedFile;
use Illuminate\Routing\Middleware\ThrottleRequests;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Facades\Storage;
use Illuminate\Support\Str;
use Tests\TestCase;

/**
 * Сквозная проверка связки Android ↔ Laravel: действия, которые мобильный
 * админ делает через /api/mobile, должны быть видны веб-админке, и наоборот.
 */
class MobileIntegrationTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();

        $this->withoutMiddleware(ThrottleRequests::class);
    }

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

    public function test_android_attempt_with_dialog_is_visible_to_staff(): void
    {
        $admin = $this->createUser('admin');
        $student = $this->createUser('student');
        $subject = $this->createSubject($admin);
        $attemptId = (string) Str::uuid();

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

    public function test_ai_settings_and_prompt_are_shared_with_web(): void
    {
        $admin = $this->createUser('admin');
        $this->seedAiModelsForTest();

        $this->actingAs($admin)
            ->patchJson('/api/mobile/ai/settings', [
                'purpose' => 'evaluation',
                'model_code' => 'mock-evaluator',
            ])
            ->assertOk()
            ->assertJsonPath('data.modelCode', 'mock-evaluator');

        $this->actingAs($admin)
            ->putJson('/api/mobile/ai/prompts/answer_evaluation', [
                'body' => 'Новая версия промпта {language}',
                'title' => 'Оценка',
            ])
            ->assertCreated()
            ->assertJsonPath('data.body', 'Новая версия промпта {language}')
            ->assertJsonPath('data.version', 2);

        $this->assertSame(
            'mock-evaluator',
            AiModelSetting::where('purpose', 'evaluation')->where('is_active', true)->value('model_code')
        );

        $this->assertSame(
            2,
            PromptTemplate::where('code', 'answer_evaluation')->firstOrFail()
                ->versions()->where('is_active', true)->value('version')
        );
    }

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
            'direction_id' => $direction->external_id,
        ])
            ->assertCreated()
            ->assertJsonPath('data.user.role', 'student');

        $this->assertDatabaseHas('users', [
            'email' => 'new-student@example.test',
            'role' => User::ROLE_USER,
        ]);
    }

    public function test_staff_cannot_modify_subjects_or_questions_through_mobile_api(): void
    {
        $admin = $this->createUser('admin');
        $staff = $this->createUser('teacher');
        $subject = $this->createSubject($admin);
        $questionId = (string) Str::uuid();

        $this->actingAs($admin)
            ->postJson("/api/mobile/admin/subjects/{$subject->external_id}/questions", [
                'id' => $questionId,
                'text' => 'Исходный текст вопроса',
                'points' => [
                    ['text' => 'Критерий оценки'],
                ],
            ])
            ->assertCreated();

        $this->actingAs($staff)
            ->patchJson("/api/mobile/admin/subjects/{$subject->external_id}", [
                'title' => 'Изменённый предмет',
            ])
            ->assertForbidden();

        $this->actingAs($staff)
            ->postJson("/api/mobile/admin/subjects/{$subject->external_id}/questions", [
                'id' => (string) Str::uuid(),
                'text' => 'Новый вопрос',
            ])
            ->assertForbidden();

        $this->actingAs($staff)
            ->patchJson(
                "/api/mobile/admin/subjects/{$subject->external_id}/questions/{$questionId}",
                ['text' => 'Изменённый вопрос']
            )
            ->assertForbidden();

        $this->actingAs($staff)
            ->deleteJson(
                "/api/mobile/admin/subjects/{$subject->external_id}/questions/{$questionId}"
            )
            ->assertForbidden();

        $this->actingAs($staff)
            ->postJson("/api/mobile/admin/subjects/{$subject->external_id}/questions/batch", [
                'questions' => [
                    [
                        'id' => (string) Str::uuid(),
                        'text' => 'Пакетный вопрос',
                    ],
                ],
            ])
            ->assertForbidden();

        $this->assertDatabaseHas('subjects', [
            'id' => $subject->id,
            'name' => 'Тестовый предмет',
        ]);

        $this->assertDatabaseHas('questions', [
            'external_id' => $questionId,
            'text' => 'Исходный текст вопроса',
            'deleted_at' => null,
        ]);

        $this->assertDatabaseCount('questions', 1);
    }

    public function test_staff_cannot_manage_users_or_materials_through_mobile_api(): void
    {
        Storage::fake('local');

        $admin = $this->createUser('admin');
        $staff = $this->createUser('teacher');
        $subject = $this->createSubject($admin);

        $storageKey = 'materials/test-lecture.txt';
        $contents = 'Учебный материал';
        Storage::disk('local')->put($storageKey, $contents);

        $material = Material::create([
            'external_id' => (string) Str::uuid(),
            'subject_id' => $subject->id,
            'uploaded_by' => $admin->id,
            'original_name' => 'lecture.txt',
            'storage_disk' => 'local',
            'storage_key' => $storageKey,
            'mime_type' => 'text/plain',
            'size_bytes' => strlen($contents),
            'checksum_sha256' => hash('sha256', $contents),
            'status' => 'uploaded',
        ]);

        $this->actingAs($staff)
            ->getJson('/api/mobile/admin/users')
            ->assertForbidden();

        $this->actingAs($staff)
            ->getJson("/api/mobile/admin/subjects/{$subject->external_id}/materials")
            ->assertOk();

        $this->actingAs($staff)
            ->postJson("/api/mobile/admin/subjects/{$subject->external_id}/materials", [])
            ->assertForbidden();

        $this->actingAs($staff)
            ->deleteJson("/api/mobile/admin/materials/{$material->external_id}")
            ->assertForbidden();

        Storage::disk('local')->assertExists($storageKey);

        $this->assertDatabaseHas('materials', [
            'id' => $material->id,
            'deleted_at' => null,
        ]);
    }

    public function test_staff_can_delete_own_mobile_attempt_but_not_another_users_attempt(): void
    {
        $admin = $this->createUser('admin');
        $staff = $this->createUser('teacher');
        $otherUser = $this->createUser('student');
        $subject = $this->createSubject($admin);

        $ownAttemptId = (string) Str::uuid();
        $otherAttemptId = (string) Str::uuid();

        $staff->assessmentAttempts()->create([
            'external_id' => $ownAttemptId,
            'subject_id' => $subject->id,
            'status' => 'graded',
            'started_at' => now(),
        ]);

        $otherUser->assessmentAttempts()->create([
            'external_id' => $otherAttemptId,
            'subject_id' => $subject->id,
            'status' => 'graded',
            'started_at' => now(),
        ]);

        $this->actingAs($staff)
            ->deleteJson("/api/mobile/attempts/{$ownAttemptId}")
            ->assertOk();

        $this->actingAs($staff)
            ->deleteJson("/api/mobile/attempts/{$otherAttemptId}")
            ->assertNotFound();

        $this->assertDatabaseMissing('assessment_attempts', [
            'external_id' => $ownAttemptId,
        ]);

        $this->assertDatabaseHas('assessment_attempts', [
            'external_id' => $otherAttemptId,
        ]);

        $this->actingAs($admin)
            ->deleteJson("/api/mobile/attempts/{$otherAttemptId}")
            ->assertOk();

        $this->assertDatabaseMissing('assessment_attempts', [
            'external_id' => $otherAttemptId,
        ]);
    }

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

    private function createDirection(): Direction
    {
        return Direction::create([
            'name' => '09.03.01 Информатика и вычислительная техника',
            'code' => '09.03.01',
            'sort_order' => 0,
            'is_active' => true,
        ]);
    }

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

    private function seedAiModelsForTest(): void
    {
        foreach (['ollama-generator' => 'generation', 'mock-evaluator' => 'evaluation'] as $code => $purpose) {
            AiModel::create([
                'code' => $code,
                'provider' => 'internal',
                'model_key' => 'mock',
                'display_name' => $code,
                'capabilities' => [$purpose => true],
                'default_parameters' => [],
                'is_active' => true,
            ]);
        }

        AiModelSetting::create([
            'purpose' => 'evaluation',
            'model_code' => 'ollama-generator',
            'parameters' => [],
            'is_active' => true,
        ]);

        $template = PromptTemplate::create([
            'code' => 'answer_evaluation',
            'purpose' => 'evaluation',
            'title' => 'Оценка',
            'is_active' => true,
        ]);

        $template->versions()->create([
            'version' => 1,
            'body' => 'Старый промпт',
            'variables' => ['language'],
            'is_active' => true,
        ]);
    }
}

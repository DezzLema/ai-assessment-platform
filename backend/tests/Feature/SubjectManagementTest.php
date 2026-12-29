<?php

namespace Tests\Feature;

use App\Models\Material;
use App\Models\Subject;
use App\Models\User;
use App\Services\AiAgentClient;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Http\UploadedFile;
use Illuminate\Support\Facades\Storage;
use Tests\TestCase;

class SubjectManagementTest extends TestCase
{
    use RefreshDatabase;

    // Админ видит все предметы, включая неактивные
    public function test_admin_can_list_all_subjects(): void
    {
        $admin = $this->createUserWithRole(User::ROLE_ADMIN);

        Subject::create([
            'name' => 'Активный предмет',
            'is_active' => true,
        ]);

        Subject::create([
            'name' => 'Неактивный предмет',
            'is_active' => false,
        ]);

        $this->actingAs($admin)
            ->getJson('/api/admin/subjects')
            ->assertOk()
            ->assertJsonCount(2, 'data');
    }

    // Создание предмета
    public function test_admin_can_create_subject(): void
    {
        $admin = $this->createUserWithRole(User::ROLE_ADMIN);

        $this->actingAs($admin)
            ->postJson('/api/admin/subjects', [
                'name' => 'Новый предмет',
                'description' => 'Описание предмета',
                'max_attempts' => 3,
                'is_active' => true,
            ])
            ->assertCreated()
            ->assertJsonPath('data.name', 'Новый предмет')
            ->assertJsonPath('data.max_attempts', 3);

        $this->assertDatabaseHas('subjects', [
            'name' => 'Новый предмет',
            'description' => 'Описание предмета',
            'max_attempts' => 3,
            'is_active' => true,
        ]);
    }

    // Изменение предмета
    public function test_admin_can_update_subject(): void
    {
        $admin = $this->createUserWithRole(User::ROLE_ADMIN);

        $subject = Subject::create([
            'name' => 'Старое название',
            'is_active' => true,
        ]);

        $this->actingAs($admin)
            ->patchJson("/api/admin/subjects/{$subject->id}", [
                'name' => 'Новое название',
                'is_active' => false,
            ])
            ->assertOk()
            ->assertJsonPath('data.name', 'Новое название')
            ->assertJsonPath('data.is_active', false);

        $this->assertDatabaseHas('subjects', [
            'id' => $subject->id,
            'name' => 'Новое название',
            'is_active' => false,
        ]);
    }

    // Загрузка материала с нарезкой через ai-agent
    public function test_admin_can_upload_and_prepare_private_material(): void
    {
        Storage::fake('local');

        $admin = $this->createUserWithRole(User::ROLE_ADMIN);
        $subject = Subject::create(['name' => 'Предмет']);

        $this->mock(AiAgentClient::class, function ($mock): void {
            $mock->shouldReceive('prepareMaterial')
                ->once()
                ->withArgs(
                    fn (string $contents, string $filename): bool => $filename === 'учебный-материал.txt'
                        && is_string($contents)
                )
                ->andReturn([
                    'data' => [
                        'summary' => [
                            'raw_characters' => 300,
                            'kept_characters' => 280,
                            'dropped_items' => 1,
                            'chunks_count' => 1,
                            'model' => 'qwen3.5:4b',
                        ],
                        'chunks' => [
                            [
                                'index' => 0,
                                'text' => 'Учебный фрагмент для генерации вопросов.',
                                'eligible' => true,
                                'skip_reason' => null,
                            ],
                        ],
                    ],
                ]);
        });

        $this->actingAs($admin)
            ->postJson("/api/admin/subjects/{$subject->id}/material", [
                'material' => UploadedFile::fake()->create(
                    'учебный-материал.txt',
                    10,
                    'text/plain'
                ),
            ])
            ->assertCreated()
            ->assertJsonPath('data.subject_id', $subject->id)
            ->assertJsonPath('data.material_original_name', 'учебный-материал.txt')
            ->assertJsonPath('data.chunks_count', 1)
            ->assertJsonPath('data.summary.model', 'qwen3.5:4b');

        $subject->refresh();

        $this->assertNotNull($subject->material_path);
        Storage::disk('local')->assertExists($subject->material_path);

        $this->assertDatabaseHas('material_chunks', [
            'subject_id' => $subject->id,
            'chunk_index' => 0,
            'text' => 'Учебный фрагмент для генерации вопросов.',
            'eligible' => true,
        ]);

        $this->assertCount(1, $subject->materialChunks);
    }

    // Лишние форматы файлов отклоняются
    public function test_admin_cannot_upload_unsupported_material(): void
    {
        Storage::fake('local');

        $admin = $this->createUserWithRole(User::ROLE_ADMIN);
        $subject = Subject::create(['name' => 'Предмет']);

        $this->actingAs($admin)
            ->postJson("/api/admin/subjects/{$subject->id}/material", [
                'material' => UploadedFile::fake()->create(
                    'script.exe',
                    10,
                    'application/octet-stream'
                ),
            ])
            ->assertUnprocessable();

        $this->assertDatabaseHas('subjects', [
            'id' => $subject->id,
            'material_path' => null,
        ]);

        $this->assertDatabaseCount('material_chunks', 0);
    }

    // Материал из веба доступен мобильным клиентам
    public function test_web_material_upload_is_visible_to_mobile_clients(): void
    {
        Storage::fake('local');

        $admin = $this->createUserWithRole(User::ROLE_ADMIN);
        $subject = Subject::create(['name' => 'Предмет']);

        $this->mock(AiAgentClient::class, function ($mock): void {
            $mock->shouldReceive('prepareMaterial')
                ->andReturn([
                    'data' => [
                        'summary' => [
                            'raw_characters' => 40,
                            'kept_characters' => 40,
                            'dropped_items' => 0,
                            'chunks_count' => 1,
                            'model' => 'qwen3.5:4b',
                        ],
                        'chunks' => [
                            [
                                'index' => 0,
                                'text' => 'Фрагмент материала для вопросов.',
                                'eligible' => true,
                                'skip_reason' => null,
                            ],
                        ],
                    ],
                ]);
        });

        $this->actingAs($admin)
            ->postJson("/api/admin/subjects/{$subject->id}/material", [
                'material' => UploadedFile::fake()->create(
                    'материал.txt',
                    10,
                    'text/plain'
                ),
            ])
            ->assertCreated();

        $material = Material::query()
            ->where('subject_id', $subject->id)
            ->firstOrFail();

        // Материал из веб-админки должен попасть в общий банк: его читают Android и iOS
        $this->actingAs($admin)
            ->getJson("/api/mobile/admin/subjects/{$subject->external_id}/materials")
            ->assertOk()
            ->assertJsonCount(1, 'data')
            ->assertJsonPath('data.0.id', $material->external_id)
            ->assertJsonPath('data.0.originalName', 'материал.txt');

        $this->actingAs($admin)
            ->get("/api/mobile/materials/{$material->external_id}/download")
            ->assertOk();

        // Повторная загрузка обновляет запись, а не создаёт дубль
        $this->actingAs($admin)
            ->postJson("/api/admin/subjects/{$subject->id}/material", [
                'material' => UploadedFile::fake()->create(
                    'материал-2.txt',
                    10,
                    'text/plain'
                ),
            ])
            ->assertCreated();

        $this->assertDatabaseCount('materials', 1);

        $this->assertSame(2, (int) $material->fresh()->version);
        $this->assertSame('материал-2.txt', $material->fresh()->original_name);
    }

    // Предмет без попыток удаляется
    public function test_admin_can_delete_subject_without_attempts(): void
    {
        Storage::fake('local');

        $admin = $this->createUserWithRole(User::ROLE_ADMIN);
        $subject = Subject::create([
            'name' => 'Предмет для удаления',
        ]);

        $this->actingAs($admin)
            ->deleteJson("/api/admin/subjects/{$subject->id}")
            ->assertOk()
            ->assertJsonPath('message', 'Предмет удалён.');

        $this->assertDatabaseMissing('subjects', ['id' => $subject->id]);
    }

    // Предмет с попытками уходит в архив
    public function test_admin_archives_subject_with_attempts_instead_of_deleting(): void
    {
        $admin = $this->createUserWithRole(User::ROLE_ADMIN);
        $student = User::factory()->create();

        $subject = Subject::create([
            'name' => 'Предмет с попыткой',
        ]);

        $attempt = $student->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'in_progress',
            'started_at' => now(),
        ]);

        $this->actingAs($admin)
            ->deleteJson("/api/admin/subjects/{$subject->id}")
            ->assertOk()
            ->assertJsonPath('archived', true)
            ->assertJsonPath('message', 'Предмет отправлен в архив: у него есть попытки.');

        $this->assertDatabaseHas('subjects', [
            'id' => $subject->id,
            'status' => 'archived',
        ]);
        $this->assertNotNull($subject->fresh()->deleted_at);
        $this->assertFalse($subject->fresh()->is_active);
        $this->assertDatabaseHas('assessment_attempts', ['id' => $attempt->id]);

        // Архивный предмет пропадает из списка
        $subjectIds = collect($this->getJson('/api/admin/subjects')->json('data'))
            ->pluck('id')
            ->all();
        $this->assertNotContains($subject->id, $subjectIds);
    }

    // Обычный пользователь не управляет предметами
    public function test_regular_user_cannot_manage_subjects(): void
    {
        $subject = Subject::create([
            'name' => 'Тестовый предмет',
        ]);

        $user = $this->createUserWithRole(User::ROLE_USER);

        $this->actingAs($user)
            ->getJson('/api/admin/subjects')
            ->assertForbidden();

        $this->actingAs($user)
            ->postJson('/api/admin/subjects', [
                'name' => 'Запрещённый предмет',
            ])
            ->assertForbidden();

        $this->actingAs($user)
            ->patchJson("/api/admin/subjects/{$subject->id}", [
                'name' => 'Изменённое название',
            ])
            ->assertForbidden();

        $this->actingAs($user)
            ->postJson("/api/admin/subjects/{$subject->id}/material", [
                'material' => UploadedFile::fake()->create(
                    'материал.txt',
                    10,
                    'text/plain'
                ),
            ])
            ->assertForbidden();

        $this->actingAs($user)
            ->deleteJson("/api/admin/subjects/{$subject->id}")
            ->assertForbidden();

        $this->assertDatabaseHas('subjects', [
            'id' => $subject->id,
            'name' => 'Тестовый предмет',
        ]);
    }

    // Преподаватель смотрит и правит, но не создаёт и не удаляет
    public function test_staff_can_view_and_edit_subjects_but_not_create_or_delete(): void
    {
        $staff = $this->createUserWithRole(User::ROLE_STAFF);

        $subject = Subject::create([
            'name' => 'Предмет преподавателя',
            'is_active' => true,
        ]);

        $this->actingAs($staff)
            ->getJson('/api/admin/subjects')
            ->assertOk()
            ->assertJsonFragment(['name' => 'Предмет преподавателя']);

        $this->actingAs($staff)
            ->patchJson("/api/admin/subjects/{$subject->id}", [
                'name' => 'Обновлено преподавателем',
                'questions_count' => 12,
            ])
            ->assertOk()
            ->assertJsonPath('data.name', 'Обновлено преподавателем')
            ->assertJsonPath('data.questions_count', 12);

        $this->actingAs($staff)
            ->postJson('/api/admin/subjects', [
                'name' => 'Нельзя создавать',
            ])
            ->assertForbidden();

        $this->actingAs($staff)
            ->deleteJson("/api/admin/subjects/{$subject->id}")
            ->assertForbidden();

        $this->assertDatabaseHas('subjects', [
            'id' => $subject->id,
            'name' => 'Обновлено преподавателем',
        ]);
    }

    // Пользователь с ролью
    private function createUserWithRole(string $role): User
    {
        $user = User::factory()->create();
        $user->forceFill(['role' => $role])->save();

        return $user;
    }
}

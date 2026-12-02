<?php

namespace Tests\Feature;

use App\Models\Subject;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Http\UploadedFile;
use Illuminate\Support\Facades\Storage;
use Tests\TestCase;

class SubjectManagementTest extends TestCase
{
    use RefreshDatabase;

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

    public function test_admin_can_upload_private_material_for_subject(): void
    {
        Storage::fake('local');

        $admin = $this->createUserWithRole(User::ROLE_ADMIN);
        $subject = Subject::create(['name' => 'Предмет']);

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
            ->assertJsonPath('data.material_original_name', 'учебный-материал.txt');

        $subject->refresh();

        $this->assertNotNull($subject->material_path);
        Storage::disk('local')->assertExists($subject->material_path);
    }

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
    }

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

    public function test_admin_cannot_delete_subject_with_attempts(): void
    {
        $admin = $this->createUserWithRole(User::ROLE_ADMIN);
        $student = User::factory()->create();

        $subject = Subject::create([
            'name' => 'Предмет с попыткой',
        ]);

        $student->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'in_progress',
            'started_at' => now(),
        ]);

        $this->actingAs($admin)
            ->deleteJson("/api/admin/subjects/{$subject->id}")
            ->assertUnprocessable();

        $this->assertDatabaseHas('subjects', ['id' => $subject->id]);
    }

    public function test_regular_user_and_staff_cannot_manage_subjects(): void
    {
        $subject = Subject::create([
            'name' => 'Тестовый предмет',
        ]);

        foreach ([User::ROLE_USER, User::ROLE_STAFF] as $role) {
            $user = $this->createUserWithRole($role);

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
        }

        $this->assertDatabaseHas('subjects', [
            'id' => $subject->id,
            'name' => 'Тестовый предмет',
        ]);
    }

    private function createUserWithRole(string $role): User
    {
        $user = User::factory()->create();
        $user->forceFill(['role' => $role])->save();

        return $user;
    }
}
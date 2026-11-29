<?php

namespace Tests\Feature;

use App\Models\Subject;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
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

    public function test_admin_can_delete_subject_without_attempts(): void
    {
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
<?php

namespace Tests\Feature;

use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

class UserManagementTest extends TestCase
{
    use RefreshDatabase;

    public function test_admin_can_list_users_without_exposing_passwords(): void
    {
        $admin = $this->createUserWithRole(User::ROLE_ADMIN);
        $this->createUserWithRole(User::ROLE_USER);

        $this->actingAs($admin)
            ->getJson('/api/admin/users')
            ->assertOk()
            ->assertJsonCount(2, 'data')
            ->assertJsonMissingPath('data.0.password');
    }

    public function test_admin_sees_protection_flags_in_user_list(): void
    {
        $admin = $this->createUserWithRole(User::ROLE_ADMIN);
        $protected = $this->createUserWithRole(User::ROLE_ADMIN);
        $protected->forceFill(['is_protected' => true])->save();

        $response = $this->actingAs($admin)
            ->getJson('/api/admin/users')
            ->assertOk();

        $rows = collect($response->json('data'))->keyBy('id');

        /*
         * Без этих полей веб-админка не может заранее заблокировать
         * кнопки для защищённого администратора и узнаёт об ограничении
         * только из ошибки 422.
         */
        $this->assertArrayHasKey('status', $rows[$protected->id]);
        $this->assertTrue((bool) $rows[$protected->id]['is_protected']);
        $this->assertFalse((bool) $rows[$admin->id]['is_protected']);
    }

    public function test_admin_can_change_another_users_role(): void
    {
        $admin = $this->createUserWithRole(User::ROLE_ADMIN);
        $user = $this->createUserWithRole(User::ROLE_USER);

        $this->actingAs($admin)
            ->patchJson("/api/admin/users/{$user->id}/role", [
                'role' => User::ROLE_STAFF,
            ])
            ->assertOk()
            ->assertJsonPath('data.role', User::ROLE_STAFF);

        $this->assertSame(User::ROLE_STAFF, $user->fresh()->role);
    }

    public function test_admin_cannot_change_their_own_role(): void
    {
        $admin = $this->createUserWithRole(User::ROLE_ADMIN);

        $this->actingAs($admin)
            ->patchJson("/api/admin/users/{$admin->id}/role", [
                'role' => User::ROLE_USER,
            ])
            ->assertUnprocessable();

        $this->assertSame(User::ROLE_ADMIN, $admin->fresh()->role);
    }

    public function test_regular_user_and_staff_cannot_manage_users(): void
    {
        $target = $this->createUserWithRole(User::ROLE_USER);

        foreach ([User::ROLE_USER, User::ROLE_STAFF] as $role) {
            $actor = $this->createUserWithRole($role);

            $this->actingAs($actor)
                ->getJson('/api/admin/users')
                ->assertForbidden();

            $this->actingAs($actor)
                ->patchJson("/api/admin/users/{$target->id}/role", [
                    'role' => User::ROLE_ADMIN,
                ])
                ->assertForbidden();
        }

        $this->assertSame(User::ROLE_USER, $target->fresh()->role);
    }

    public function test_role_must_be_one_of_the_supported_roles(): void
    {
        $admin = $this->createUserWithRole(User::ROLE_ADMIN);
        $user = $this->createUserWithRole(User::ROLE_USER);

        $this->actingAs($admin)
            ->patchJson("/api/admin/users/{$user->id}/role", [
                'role' => 'superadmin',
            ])
            ->assertUnprocessable();

        $this->assertSame(User::ROLE_USER, $user->fresh()->role);
    }

    public function test_admin_can_create_user(): void
    {
        $admin = $this->createUserWithRole(User::ROLE_ADMIN);

        $this->actingAs($admin)
            ->postJson('/api/admin/users', [
                'name' => 'Сидоров Сидор',
                'email' => 'sidorov@example.test',
                'password' => 'strong-password',
                'role' => User::ROLE_STAFF,
            ])
            ->assertCreated()
            ->assertJsonPath('data.name', 'Сидоров Сидор')
            ->assertJsonPath('data.role', User::ROLE_STAFF);

        $user = User::where('email', 'sidorov@example.test')->firstOrFail();
        $this->assertNotNull($user->external_id);
        $this->assertNotNull($user->email_verified_at);
    }

    public function test_admin_can_delete_user_but_not_self(): void
    {
        $admin = $this->createUserWithRole(User::ROLE_ADMIN);
        $target = $this->createUserWithRole(User::ROLE_USER);

        $this->actingAs($admin)
            ->deleteJson("/api/admin/users/{$target->id}")
            ->assertOk();

        $this->assertSoftDeleted('users', ['id' => $target->id]);
        $this->assertSame(User::STATUS_BLOCKED, $target->fresh()->status);

        $this->actingAs($admin)
            ->deleteJson("/api/admin/users/{$admin->id}")
            ->assertUnprocessable();
    }

    private function createUserWithRole(string $role): User
    {
        $user = User::factory()->create();
        $user->forceFill(['role' => $role])->save();

        return $user;
    }
}
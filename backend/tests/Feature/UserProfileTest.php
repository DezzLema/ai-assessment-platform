<?php

namespace Tests\Feature;

use App\Models\Direction;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

class UserProfileTest extends TestCase
{
    use RefreshDatabase;

    // Роль по умолчанию user и её нельзя подставить через create
    public function test_role_defaults_to_user_and_cannot_be_mass_assigned(): void
    {
        $user = User::create([
            'name' => 'Тестовый Пользователь',
            'email' => 'user@example.test',
            'password' => 'test-password',
            'role' => User::ROLE_ADMIN,
        ]);

        $this->assertSame(User::ROLE_USER, $user->fresh()->role);
    }

    // Пользователь связан с направлением в обе стороны
    public function test_user_can_belong_to_a_direction(): void
    {
        $direction = Direction::create([
            'name' => 'ИВТ',
        ]);

        $user = User::create([
            'name' => 'Тестовый Пользователь',
            'email' => 'direction@example.test',
            'password' => 'test-password',
            'direction_id' => $direction->id,
        ]);

        $this->assertTrue($user->direction->is($direction));
        $this->assertCount(1, $direction->users);
    }
}

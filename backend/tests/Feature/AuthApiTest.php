<?php

namespace Tests\Feature;

use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Foundation\Http\Middleware\ValidateCsrfToken;
use Illuminate\Routing\Middleware\ThrottleRequests;
use Tests\TestCase;

class AuthApiTest extends TestCase
{
    use RefreshDatabase;

    // Отключаем CSRF и троттлинг, Origin ставим как у веба
    protected function setUp(): void
    {
        parent::setUp();

        $this->withoutMiddleware(ValidateCsrfToken::class);
        $this->withoutMiddleware(ThrottleRequests::class);
        $this->withHeader('Origin', 'http://localhost:3000');
    }

    // Вход, просмотр профиля и выход
    public function test_verified_user_can_log_in_view_profile_and_log_out(): void
    {
        $user = User::create([
            'name' => 'Тестовый Пользователь',
            'email' => 'login@example.test',
            'password' => 'test-password',
        ]);

        $user->forceFill([
            'email_verified_at' => now(),
        ])->save();

        $this->postJson('/api/login', [
            'email' => 'login@example.test',
            'password' => 'test-password',
        ])
            ->assertOk()
            ->assertJsonPath('data.email', 'login@example.test')
            ->assertJsonPath('data.role', User::ROLE_USER);

        $this->getJson('/api/me')
            ->assertOk()
            ->assertJsonPath('data.name', 'Тестовый Пользователь');

        $this->postJson('/api/logout')
            ->assertOk();

        $this->app['auth']->forgetGuards();

        $this->getJson('/api/me')
            ->assertUnauthorized();
    }

    // Без подтверждённой почты вход закрыт
    public function test_user_with_unverified_email_cannot_log_in(): void
    {
        User::create([
            'name' => 'Неподтверждённый Пользователь',
            'email' => 'unverified@example.test',
            'password' => 'test-password',
        ]);

        $this->postJson('/api/login', [
            'email' => 'unverified@example.test',
            'password' => 'test-password',
        ])
            ->assertForbidden()
            ->assertJsonPath('message', 'Сначала подтвердите электронную почту.');
    }

    // Неверный пароль не пускает в систему
    public function test_login_rejects_incorrect_password(): void
    {
        User::create([
            'name' => 'Тестовый Пользователь',
            'email' => 'wrong-password@example.test',
            'password' => 'correct-password',
        ]);

        $this->postJson('/api/login', [
            'email' => 'wrong-password@example.test',
            'password' => 'incorrect-password',
        ])
            ->assertUnauthorized();
    }
}
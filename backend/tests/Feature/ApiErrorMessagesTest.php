<?php

namespace Tests\Feature;

use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Facades\Log;
use Tests\TestCase;

/**
 * Тексты ошибок API — только на русском, без английских сообщений Laravel.
 * Технический код ошибки при этом пишется в лог для отладки.
 */
class ApiErrorMessagesTest extends TestCase
{
    use RefreshDatabase;

    public function test_web_validation_errors_are_russian(): void
    {
        $this->postJson('/api/login', ['email' => 'not-an-email'])
            ->assertStatus(422)
            ->assertJsonPath('code', 'validation_failed')
            ->assertJsonPath('message', 'Проверьте правильность заполнения полей.')
            ->assertJsonPath('errors.email.0', 'Поле «электронная почта» должно содержать корректный адрес электронной почты.')
            ->assertJsonPath('errors.password.0', 'Поле «пароль» обязательно для заполнения.');
    }

    public function test_web_unauthenticated_error_is_russian(): void
    {
        $this->getJson('/api/attempts')
            ->assertUnauthorized()
            ->assertJsonPath('code', 'unauthenticated')
            ->assertJsonPath('message', 'Требуется вход в систему.');
    }

    public function test_web_not_found_error_is_russian(): void
    {
        $this->getJson('/api/no-such-endpoint')
            ->assertNotFound()
            ->assertJsonPath('code', 'not_found')
            ->assertJsonPath('message', 'Запрошенные данные не найдены.');
    }

    public function test_web_method_not_allowed_error_is_russian(): void
    {
        $this->deleteJson('/api/login')
            ->assertStatus(405)
            ->assertJsonPath('code', 'method_not_allowed')
            ->assertJsonPath('message', 'Метод не поддерживается.');
    }

    public function test_mobile_unauthenticated_error_is_russian(): void
    {
        $this->getJson('/api/mobile/ai')
            ->assertUnauthorized()
            ->assertJsonPath('code', 'unauthenticated')
            ->assertJsonPath('message', 'Требуется вход в систему.')
            ->assertJsonPath('details', null);
    }

    public function test_mobile_forbidden_error_is_russian(): void
    {
        $staff = User::factory()->create(['password' => Hash::make('secret-password')]);
        $staff->forceFill([
            'role' => User::ROLE_STAFF,
            'status' => User::STATUS_ACTIVE,
        ])->save();

        $this->actingAs($staff)
            ->getJson('/api/mobile/ai')
            ->assertForbidden()
            ->assertJsonPath('code', 'forbidden')
            ->assertJsonPath('message', 'Недостаточно прав для этого действия.');
    }

    public function test_api_error_code_is_logged_for_debugging(): void
    {
        Log::spy();

        $this->getJson('/api/attempts')->assertUnauthorized();

        Log::shouldHaveReceived('warning')->withArgs(function (string $message, array $context): bool {
            return $message === 'API error'
                && ($context['status'] ?? null) === 401
                && ($context['code'] ?? null) === 'unauthenticated'
                && ($context['path'] ?? null) === 'api/attempts';
        })->once();
    }
}

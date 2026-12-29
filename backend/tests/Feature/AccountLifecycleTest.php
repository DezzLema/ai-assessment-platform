<?php

namespace Tests\Feature;

use App\Models\AssessmentAttempt;
use App\Models\Subject;
use App\Models\User;
use Illuminate\Foundation\Http\Middleware\ValidateCsrfToken;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Routing\Middleware\ThrottleRequests;
use Illuminate\Support\Facades\Hash;
use Tests\TestCase;

// Жизненный цикл аккаунта: смена пароля, блокировка, удаление и очистка
class AccountLifecycleTest extends TestCase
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

    // Смена пароля в вебе требует текущий пароль и отзывает токены
    public function test_web_password_change_requires_current_password_and_revokes_tokens(): void
    {
        $user = $this->createUser();
        $user->createToken('phone-one');
        $user->createToken('phone-two');

        $this->actingAs($user)
            ->postJson('/api/me/password', [
                'current_password' => 'wrong-password',
                'password' => 'new-strong-password',
                'password_confirmation' => 'new-strong-password',
            ])
            ->assertUnprocessable()
            ->assertJsonValidationErrors('current_password');

        $this->assertSame(2, $user->tokens()->count());

        $this->actingAs($user)
            ->postJson('/api/me/password', [
                'current_password' => 'secret-password',
                'password' => 'new-strong-password',
                'password_confirmation' => 'new-strong-password',
            ])
            ->assertOk();

        $user->refresh();

        $this->assertTrue(Hash::check('new-strong-password', $user->password));
        $this->assertNotNull($user->password_changed_at);
        $this->assertSame(0, $user->tokens()->count());
    }

    // В мобильном клиенте текущий токен остаётся, остальные отзываются
    public function test_mobile_password_change_keeps_current_token_and_revokes_others(): void
    {
        $user = $this->createUser();
        $currentToken = $user->createToken('current')->plainTextToken;
        $otherToken = $user->createToken('other')->plainTextToken;

        $this->withHeader('Authorization', 'Bearer '.$currentToken)
            ->postJson('/api/mobile/me/password', [
                'current_password' => 'secret-password',
                'password' => 'new-strong-password',
                'password_confirmation' => 'new-strong-password',
            ])
            ->assertOk();

        $this->assertSame(1, $user->tokens()->count());

        // В тестах контейнер живёт между запросами: сбрасываем кэш guard,
        // чтобы проверка токенов была честной.
        $this->app['auth']->forgetGuards();

        $this->withHeader('Authorization', 'Bearer '.$currentToken)
            ->getJson('/api/mobile/me')
            ->assertOk();

        $this->app['auth']->forgetGuards();

        $this->withHeader('Authorization', 'Bearer '.$otherToken)
            ->getJson('/api/mobile/me')
            ->assertUnauthorized();

        $this->assertSame(1, $user->tokens()->count());
    }

    // Заблокированный и удалённый пользователь не входит в веб
    public function test_blocked_and_deleted_users_cannot_log_in_to_web(): void
    {
        $blocked = $this->createUser();
        $blocked->forceFill(['status' => User::STATUS_BLOCKED])->save();

        $this->postJson('/api/login', [
            'email' => $blocked->email,
            'password' => 'secret-password',
        ])
            ->assertForbidden()
            ->assertJsonPath('message', 'Аккаунт заблокирован.');

        $deleted = $this->createUser();
        $deleted->forceFill(['deleted_at' => now()])->save();

        $this->postJson('/api/login', [
            'email' => $deleted->email,
            'password' => 'secret-password',
        ])
            ->assertForbidden()
            ->assertJsonPath('message', 'Аккаунт заблокирован.');
    }

    // Удаление аккаунта освобождает почту и закрывает вход
    public function test_deleted_account_frees_email_and_cannot_log_in(): void
    {
        $user = $this->createUser();
        $originalEmail = $user->email;
        $token = $user->createToken('phone')->plainTextToken;

        $this->withHeader('Authorization', 'Bearer '.$token)
            ->postJson('/api/mobile/auth/delete-account')
            ->assertOk();

        $user->refresh();

        $this->assertStringStartsWith('deleted+', $user->email);
        $this->assertStringEndsWith('@invalid.local', $user->email);
        $this->assertNotSame($originalEmail, $user->email);
        $this->assertSame(User::STATUS_BLOCKED, $user->status);
        $this->assertNotNull($user->deleted_at);
        $this->assertNotNull($user->purge_after);
        $this->assertTrue($user->purge_after->isFuture());

        // Старый адрес больше не занят: его можно запросить заново.
        $this->postJson('/api/mobile/auth/register/request-code', [
            'email' => $originalEmail,
        ])->assertOk();

        // Вход по старой почте невозможен: пользователя с ней нет.
        $this->postJson('/api/mobile/auth/login', [
            'email' => $originalEmail,
            'password' => 'secret-password',
        ])->assertStatus(401);

        // Вход по служебной почте blocked.
        $this->postJson('/api/mobile/auth/login', [
            'email' => $user->email,
            'password' => 'secret-password',
        ])->assertStatus(403);
    }

    // Очистка удаляет аккаунты без истории и обезличивает остальные
    public function test_accounts_purge_command_deletes_and_anonymizes(): void
    {
        $subject = Subject::create(['name' => 'Предмет', 'is_active' => true]);

        $emptyUser = $this->createUser();
        $emptyUser->forceFill([
            'status' => User::STATUS_BLOCKED,
            'deleted_at' => now()->subDays(40),
            'deletion_requested_at' => now()->subDays(40),
            'purge_after' => now()->subDay(),
        ])->save();

        $withHistory = $this->createUser();
        $withHistory->forceFill([
            'status' => User::STATUS_BLOCKED,
            'deleted_at' => now()->subDays(40),
            'deletion_requested_at' => now()->subDays(40),
            'purge_after' => now()->subDay(),
        ])->save();

        AssessmentAttempt::create([
            'user_id' => $withHistory->id,
            'subject_id' => $subject->id,
            'status' => 'graded',
            'started_at' => now()->subDays(50),
        ]);

        $futureUser = $this->createUser();
        $futureUser->forceFill([
            'status' => User::STATUS_BLOCKED,
            'deleted_at' => now(),
            'purge_after' => now()->addDays(10),
        ])->save();

        $this->artisan('accounts:purge')->assertExitCode(0);

        $this->assertDatabaseMissing('users', ['id' => $emptyUser->id]);

        $this->assertDatabaseHas('users', [
            'id' => $withHistory->id,
            'name' => 'Удалённый пользователь',
        ]);

        $this->assertSame(
            'purged+'.$withHistory->id.'@invalid.local',
            $withHistory->fresh()->email
        );
        $this->assertNull($withHistory->fresh()->purge_after);

        $this->assertDatabaseHas('users', [
            'id' => $futureUser->id,
        ]);
    }

    // Пользователь с известным паролем
    private function createUser(): User
    {
        $user = User::factory()->create();
        $user->forceFill([
            'status' => User::STATUS_ACTIVE,
            'password' => Hash::make('secret-password'),
        ])->save();

        return $user->refresh();
    }
}

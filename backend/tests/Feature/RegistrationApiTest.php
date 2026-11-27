<?php

namespace Tests\Feature;

use App\Models\EmailVerificationCode;
use App\Models\User;
use Illuminate\Foundation\Http\Middleware\ValidateCsrfToken;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Routing\Middleware\ThrottleRequests;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Facades\Mail;
use Tests\TestCase;

class RegistrationApiTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();

        $this->withoutMiddleware(ThrottleRequests::class);
        $this->withoutMiddleware(ValidateCsrfToken::class);
        $this->withHeader('Origin', 'http://localhost:3000');
    }

    public function test_valid_code_creates_a_verified_user_with_user_role(): void
    {
        EmailVerificationCode::create([
            'email' => 'new-user@example.test',
            'code_hash' => Hash::make('123456'),
            'expires_at' => now()->addMinutes(10),
            'last_sent_at' => now(),
            'attempts' => 0,
        ]);

        $this->postJson('/api/register/verify', [
            'name' => 'Новый Пользователь',
            'email' => 'new-user@example.test',
            'code' => '123456',
            'password' => 'strong-password',
            'password_confirmation' => 'strong-password',
            'role' => User::ROLE_ADMIN,
        ])
            ->assertCreated()
            ->assertJsonPath('data.role', User::ROLE_USER)
            ->assertJsonPath('data.email', 'new-user@example.test');

        $user = User::where('email', 'new-user@example.test')->firstOrFail();

        $this->assertNotNull($user->email_verified_at);
        $this->assertSame(User::ROLE_USER, $user->role);

        $this->assertDatabaseMissing('email_verification_codes', [
            'email' => 'new-user@example.test',
        ]);
    }

    public function test_wrong_code_increments_attempts(): void
    {
        EmailVerificationCode::create([
            'email' => 'wrong-code@example.test',
            'code_hash' => Hash::make('123456'),
            'expires_at' => now()->addMinutes(10),
            'last_sent_at' => now(),
            'attempts' => 0,
        ]);

        $this->postJson('/api/register/verify', [
            'name' => 'Тестовый Пользователь',
            'email' => 'wrong-code@example.test',
            'code' => '654321',
            'password' => 'strong-password',
            'password_confirmation' => 'strong-password',
        ])
            ->assertUnprocessable()
            ->assertJsonValidationErrors('code');

        $this->assertDatabaseHas('email_verification_codes', [
            'email' => 'wrong-code@example.test',
            'attempts' => 1,
        ]);

        $this->assertDatabaseMissing('users', [
            'email' => 'wrong-code@example.test',
        ]);
    }

    public function test_expired_code_cannot_create_an_account(): void
    {
        EmailVerificationCode::create([
            'email' => 'expired-code@example.test',
            'code_hash' => Hash::make('123456'),
            'expires_at' => now()->subMinute(),
            'last_sent_at' => now()->subMinutes(11),
            'attempts' => 0,
        ]);

        $this->postJson('/api/register/verify', [
            'name' => 'Тестовый Пользователь',
            'email' => 'expired-code@example.test',
            'code' => '123456',
            'password' => 'strong-password',
            'password_confirmation' => 'strong-password',
        ])
            ->assertUnprocessable()
            ->assertJsonValidationErrors('code');

        $this->assertDatabaseMissing('users', [
            'email' => 'expired-code@example.test',
        ]);
    }

    public function test_request_code_stores_hashed_code_and_limits_resends(): void
    {
        Mail::fake();

        $this->postJson('/api/register/request-code', [
            'email' => 'code-request@example.test',
        ])->assertOk();

        $verification = EmailVerificationCode::where(
            'email',
            'code-request@example.test'
        )->firstOrFail();

        $this->assertNotSame('123456', $verification->code_hash);
        $this->assertTrue($verification->expires_at->isFuture());
        $this->assertSame(0, $verification->attempts);

        $this->postJson('/api/register/request-code', [
            'email' => 'code-request@example.test',
        ])->assertTooManyRequests();
    }

    public function test_verification_code_is_deleted_after_five_wrong_attempts(): void
    {
        EmailVerificationCode::create([
            'email' => 'five-attempts@example.test',
            'code_hash' => Hash::make('123456'),
            'expires_at' => now()->addMinutes(10),
            'last_sent_at' => now(),
            'attempts' => 0,
        ]);

        for ($attempt = 1; $attempt <= 5; $attempt++) {
            $this->postJson('/api/register/verify', [
                'name' => 'Тестовый Пользователь',
                'email' => 'five-attempts@example.test',
                'code' => '654321',
                'password' => 'strong-password',
                'password_confirmation' => 'strong-password',
            ])->assertUnprocessable();
        }

        $this->assertDatabaseMissing('email_verification_codes', [
            'email' => 'five-attempts@example.test',
        ]);
    }
}
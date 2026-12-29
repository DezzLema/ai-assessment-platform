<?php

namespace Tests\Feature;

use App\Models\Direction;
use App\Models\EmailVerificationCode;
use App\Models\User;
use Illuminate\Foundation\Http\Middleware\ValidateCsrfToken;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Routing\Middleware\ThrottleRequests;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Facades\Mail;
use Illuminate\Support\Str;
use Tests\TestCase;

class RegistrationApiTest extends TestCase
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

    // Верный код создаёт подтверждённого пользователя с ролью user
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
            'consent' => true,
            'role' => User::ROLE_ADMIN,
        ])
            ->assertCreated()
            ->assertJsonPath('data.role', User::ROLE_USER)
            ->assertJsonPath('data.email', 'new-user@example.test');

        $user = User::where('email', 'new-user@example.test')->firstOrFail();

        $this->assertNotNull($user->email_verified_at);
        $this->assertNotNull($user->personal_data_consent_at);
        $this->assertSame(User::ROLE_USER, $user->role);

        $this->assertDatabaseMissing('email_verification_codes', [
            'email' => 'new-user@example.test',
        ]);
    }

    // Неверный код увеличивает счётчик попыток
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
            'consent' => true,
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

    // Просроченный код не создаёт аккаунт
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
            'consent' => true,
        ])
            ->assertUnprocessable()
            ->assertJsonValidationErrors('code');

        $this->assertDatabaseMissing('users', [
            'email' => 'expired-code@example.test',
        ]);
    }

    // Направление можно передать UUID или кодом
    public function test_registration_accepts_direction_uuid_and_code(): void
    {
        $direction = Direction::create([
            'name' => '09.03.01 Информатика и вычислительная техника',
            'code' => '09.03.01',
            'is_active' => true,
        ]);

        EmailVerificationCode::create([
            'email' => 'uuid-direction@example.test',
            'code_hash' => Hash::make('123456'),
            'expires_at' => now()->addMinutes(10),
            'last_sent_at' => now(),
            'attempts' => 0,
        ]);

        // Веб-форма отправляет UUID из /api/mobile/directions
        $this->postJson('/api/register/verify', [
            'name' => 'Студент с UUID',
            'email' => 'uuid-direction@example.test',
            'code' => '123456',
            'password' => 'strong-password',
            'password_confirmation' => 'strong-password',
            'consent' => true,
            'direction_id' => $direction->external_id,
        ])
            ->assertCreated()
            ->assertJsonPath('data.direction.id', $direction->id);

        $this->assertSame(
            $direction->id,
            User::where('email', 'uuid-direction@example.test')->firstOrFail()->direction_id
        );

        EmailVerificationCode::create([
            'email' => 'code-direction@example.test',
            'code_hash' => Hash::make('654321'),
            'expires_at' => now()->addMinutes(10),
            'last_sent_at' => now(),
            'attempts' => 0,
        ]);

        // Код направления тоже подходит
        $this->postJson('/api/register/verify', [
            'name' => 'Студент с кодом',
            'email' => 'code-direction@example.test',
            'code' => '654321',
            'password' => 'strong-password',
            'password_confirmation' => 'strong-password',
            'consent' => true,
            'direction_code' => '09.03.01',
        ])
            ->assertCreated()
            ->assertJsonPath('data.direction.id', $direction->id);
    }

    // Неизвестное направление отклоняется
    public function test_registration_rejects_unknown_direction(): void
    {
        EmailVerificationCode::create([
            'email' => 'bad-direction@example.test',
            'code_hash' => Hash::make('123456'),
            'expires_at' => now()->addMinutes(10),
            'last_sent_at' => now(),
            'attempts' => 0,
        ]);

        $this->postJson('/api/register/verify', [
            'name' => 'Студент без направления',
            'email' => 'bad-direction@example.test',
            'code' => '123456',
            'password' => 'strong-password',
            'password_confirmation' => 'strong-password',
            'consent' => true,
            'direction_id' => (string) Str::uuid(),
        ])
            ->assertUnprocessable()
            ->assertJsonValidationErrors('direction_id');

        $this->assertDatabaseMissing('users', [
            'email' => 'bad-direction@example.test',
        ]);
    }

    // Код хранится хешем, повторная отправка ограничена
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

    // Слишком короткое имя отклоняется, как и в админском store
    public function test_registration_rejects_too_short_name(): void
    {
        EmailVerificationCode::create([
            'email' => 'short-name@example.test',
            'code_hash' => Hash::make('123456'),
            'expires_at' => now()->addMinutes(10),
            'last_sent_at' => now(),
            'attempts' => 0,
        ]);

        $this->postJson('/api/register/verify', [
            'name' => 'А',
            'email' => 'short-name@example.test',
            'code' => '123456',
            'password' => 'strong-password',
            'password_confirmation' => 'strong-password',
            'consent' => true,
        ])
            ->assertUnprocessable()
            ->assertJsonValidationErrors('name');
    }

    // Ошибка несовпадения паролей приходит на поле подтверждения
    public function test_password_mismatch_is_reported_on_confirmation_field(): void
    {
        EmailVerificationCode::create([
            'email' => 'password-mismatch@example.test',
            'code_hash' => Hash::make('123456'),
            'expires_at' => now()->addMinutes(10),
            'last_sent_at' => now(),
            'attempts' => 0,
        ]);

        $this->postJson('/api/register/verify', [
            'name' => 'Тестовый Пользователь',
            'email' => 'password-mismatch@example.test',
            'code' => '123456',
            'password' => 'strong-password',
            'password_confirmation' => 'another-password',
            'consent' => true,
        ])
            ->assertUnprocessable()
            ->assertJsonValidationErrors('password_confirmation')
            ->assertJsonMissingValidationErrors('password');
    }

    // Без согласия на обработку ПДн аккаунт не создаётся
    public function test_registration_requires_personal_data_consent(): void
    {
        EmailVerificationCode::create([
            'email' => 'no-consent@example.test',
            'code_hash' => Hash::make('123456'),
            'expires_at' => now()->addMinutes(10),
            'last_sent_at' => now(),
            'attempts' => 0,
        ]);

        $this->postJson('/api/register/verify', [
            'name' => 'Тестовый Пользователь',
            'email' => 'no-consent@example.test',
            'code' => '123456',
            'password' => 'strong-password',
            'password_confirmation' => 'strong-password',
        ])
            ->assertUnprocessable()
            ->assertJsonValidationErrors('consent');

        $this->assertDatabaseMissing('users', [
            'email' => 'no-consent@example.test',
        ]);
    }

    // Занятая почта даёт ошибку в том же ключе, что и request-code
    public function test_registration_reports_taken_email_on_email_field(): void
    {
        User::factory()->create(['email' => 'taken@example.test']);

        $this->postJson('/api/register/verify', [
            'name' => 'Тестовый Пользователь',
            'email' => 'taken@example.test',
            'code' => '123456',
            'password' => 'strong-password',
            'password_confirmation' => 'strong-password',
            'consent' => true,
        ])
            ->assertUnprocessable()
            ->assertJsonValidationErrors('email')
            ->assertJsonMissingValidationErrors('code');
    }

    // После пяти неверных попыток код блокируется до нового запроса
    public function test_verification_code_blocks_after_five_wrong_attempts(): void
    {
        EmailVerificationCode::create([
            'email' => 'five-attempts@example.test',
            'code_hash' => Hash::make('123456'),
            'expires_at' => now()->addMinutes(10),
            'last_sent_at' => now(),
            'attempts' => 0,
        ]);

        for ($attempt = 1; $attempt <= 5; $attempt++) {
            $response = $this->postJson('/api/register/verify', [
                'name' => 'Тестовый Пользователь',
                'email' => 'five-attempts@example.test',
                'code' => '654321',
                'password' => 'strong-password',
                'password_confirmation' => 'strong-password',
                'consent' => true,
            ]);

            $response
                ->assertUnprocessable()
                ->assertJsonValidationErrors('code');

            if ($attempt < 5) {
                $response->assertJsonPath('errors.code.0', 'Неверный код подтверждения.');
            } else {
                $response->assertJsonPath(
                    'errors.code.0',
                    'Превышено число попыток ввода кода. Запросите новый код.'
                );
            }
        }

        $this->assertDatabaseHas('email_verification_codes', [
            'email' => 'five-attempts@example.test',
            'attempts' => 5,
        ]);

        // Повторная попытка тоже получает понятное сообщение, а не «код не найден».
        $this->postJson('/api/register/verify', [
            'name' => 'Тестовый Пользователь',
            'email' => 'five-attempts@example.test',
            'code' => '654321',
            'password' => 'strong-password',
            'password_confirmation' => 'strong-password',
            'consent' => true,
        ])
            ->assertUnprocessable()
            ->assertJsonPath(
                'errors.code.0',
                'Превышено число попыток ввода кода. Запросите новый код.'
            );
    }
}

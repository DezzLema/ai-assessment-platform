<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\Direction;
use App\Models\EmailVerificationCode;
use App\Models\User;
use App\Support\AuditLogger;
use App\Support\MobilePresenter;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Facades\Mail;
use Illuminate\Support\Str;
use Illuminate\Validation\ValidationException;

/**
 * Вход и регистрация мобильного клиента.
 * Вместо cookie Android получает bearer-токен Sanctum.
 */
class MobileAuthController extends Controller
{
    // Вход по паролю: считает неудачные попытки и выдаёт токен.
    public function login(Request $request, AuditLogger $audit): JsonResponse
    {
        $validated = $request->validate([
            'email' => ['required', 'email', 'max:320'],
            'password' => ['required', 'string'],
            'device_name' => ['nullable', 'string', 'max:100'],
        ]);

        $email = strtolower(trim($validated['email']));
        $user = User::where('email', $email)->first();

        if ($user === null || ! Hash::check($validated['password'], $user->password)) {
            if ($user !== null) {
                $user->increment('failed_login_attempts');

                if ($user->failed_login_attempts >= 5) {
                    $user->forceFill([
                        'locked_until' => now()->addMinutes(15),
                    ])->save();
                }
            }

            return $this->error('invalid_credentials', 'Неверная почта или пароль.', 401);
        }

        if ($user->locked_until !== null && $user->locked_until->isFuture()) {
            return $this->error(
                'account_locked',
                'Слишком много попыток входа. Повторите позже.',
                423
            );
        }

        if ($user->isBlocked()) {
            return $this->error('account_blocked', 'Аккаунт заблокирован.', 403);
        }

        if ($user->email_verified_at === null) {
            return $this->error(
                'email_not_verified',
                'Сначала подтвердите электронную почту.',
                403
            );
        }

        $user->forceFill([
            'last_login_at' => now(),
            'failed_login_attempts' => 0,
            'locked_until' => null,
        ])->save();

        $audit->log($user, 'mobile.login', 'user', $user->external_id, null, null, $request);

        return response()->json([
            'data' => [
                'token' => $this->issueToken($user, $validated['device_name'] ?? 'Android'),
                'tokenType' => 'Bearer',
                'user' => MobilePresenter::user($user),
            ],
        ]);
    }

    // Текущий пользователь.
    public function me(Request $request): JsonResponse
    {
        return response()->json(['data' => MobilePresenter::user($request->user())]);
    }

    // Правит ФИО и направление в своём профиле.
    public function updateProfile(Request $request): JsonResponse
    {
        $validated = $request->validate([
            'full_name' => ['sometimes', 'string', 'min:3', 'max:300'],
            'direction_id' => ['sometimes', 'nullable', 'uuid'],
        ]);

        /** @var User $user */
        $user = $request->user();

        if (array_key_exists('full_name', $validated)) {
            $user->name = trim($validated['full_name']);
        }

        if (array_key_exists('direction_id', $validated)) {
            $direction = $validated['direction_id'] === null
                ? null
                : Direction::where('external_id', $validated['direction_id'])->first();

            if ($validated['direction_id'] !== null && $direction === null) {
                throw ValidationException::withMessages([
                    'direction_id' => ['Направление не найдено.'],
                ]);
            }

            $user->direction_id = $direction?->id;
        }

        $user->save();

        return response()->json(['data' => MobilePresenter::user($user->refresh())]);
    }

    // Удаляет текущий токен.
    public function logout(Request $request): JsonResponse
    {
        $request->user()?->currentAccessToken()?->delete();

        return response()->json(['message' => 'Вы вышли из системы.']);
    }

    // Присылает код подтверждения на почту.
    public function requestCode(Request $request): JsonResponse
    {
        $email = strtolower(trim((string) $request->input('email')));

        $validated = validator(
            ['email' => $email],
            ['email' => ['required', 'email', 'max:320', 'unique:users,email']]
        )->validate();

        $existing = EmailVerificationCode::where('email', $validated['email'])->first();

        if ($existing !== null && $existing->last_sent_at->isAfter(now()->subMinute())) {
            return response()->json([
                'message' => 'Запросить новый код можно не чаще одного раза в минуту.',
            ], 429);
        }

        $code = (string) random_int(100000, 999999);

        EmailVerificationCode::updateOrCreate(
            ['email' => $validated['email']],
            [
                'code_hash' => Hash::make($code),
                'expires_at' => now()->addMinutes(10),
                'last_sent_at' => now(),
                'attempts' => 0,
            ]
        );

        Mail::raw(
            "Ваш код подтверждения: {$code}\nКод действует 10 минут.",
            function ($message) use ($validated): void {
                $message
                    ->to($validated['email'])
                    ->subject('Код подтверждения электронной почты');
            }
        );

        $response = [
            'message' => 'Если адрес подходит для регистрации, код подтверждения отправлен.',
            'expiresAt' => now()->addMinutes(10)->toIso8601ZuluString(),
        ];

        if (config('mobile.debug_verification_codes') && app()->environment(['local', 'testing'])) {
            $response['debugCode'] = $code;
        }

        return response()->json($response);
    }

    // Проверяет код, заводит аккаунт и сразу выдаёт токен.
    public function verify(Request $request, AuditLogger $audit): JsonResponse
    {
        $validated = $request->validate([
            'full_name' => ['required', 'string', 'min:3', 'max:300'],
            'email' => ['required', 'email', 'max:320'],
            'code' => ['required', 'digits:6'],
            'password' => ['required', 'string', 'min:8'],
            'password_confirmation' => ['required', 'string', 'same:password'],
            'consent' => ['accepted'],
            'direction_id' => ['nullable', 'uuid'],
            'direction_code' => ['nullable', 'string', 'max:50'],
            'device_name' => ['nullable', 'string', 'max:100'],
        ], [], [
            'consent' => 'согласие на обработку персональных данных',
        ]);

        $email = strtolower(trim($validated['email']));

        $result = DB::transaction(function () use ($validated, $email): array {
            if (User::where('email', $email)->exists()) {
                return [
                    'error' => 'Пользователь с такой почтой уже зарегистрирован.',
                    'field' => 'email',
                ];
            }

            $verification = EmailVerificationCode::where('email', $email)
                ->lockForUpdate()
                ->first();

            if ($verification === null || $verification->expires_at->isPast()) {
                return ['error' => 'Код не найден или срок его действия истёк. Запросите новый код.'];
            }

            if ($verification->attempts >= 5) {
                return ['error' => 'Превышено число попыток ввода кода. Запросите новый код.'];
            }

            if (! Hash::check($validated['code'], $verification->code_hash)) {
                $verification->attempts = (int) $verification->attempts + 1;
                $verification->save();

                if ($verification->attempts >= 5) {
                    return ['error' => 'Превышено число попыток ввода кода. Запросите новый код.'];
                }

                return ['error' => 'Неверный код подтверждения.'];
            }

            $direction = $validated['direction_id'] ?? null;
            $directionCode = $validated['direction_code'] ?? null;

            $directionModel = $direction !== null
                ? Direction::where('external_id', $direction)->first()
                : ($directionCode !== null
                    ? Direction::where('code', $directionCode)->first()
                    : null);

            if (($direction !== null || $directionCode !== null) && $directionModel === null) {
                return ['error' => 'Направление не найдено.', 'field' => 'direction_id'];
            }

            $user = new User;
            $user->forceFill([
                'name' => trim($validated['full_name']),
                'email' => $email,
                'password' => $validated['password'],
                'direction_id' => $directionModel?->id,
                'role' => User::ROLE_USER,
                'status' => User::STATUS_ACTIVE,
                'email_verified_at' => now(),
                'personal_data_consent_at' => now(),
            ]);
            $user->save();

            $user->forceFill([
                'external_id' => $user->ensureExternalId(),
            ])->save();

            $verification->delete();

            return ['user' => $user];
        });

        if (isset($result['error'])) {
            $field = $result['field'] ?? 'code';

            throw ValidationException::withMessages([
                $field => [$result['error']],
            ]);
        }

        /** @var User $user */
        $user = $result['user'];

        $audit->log($user, 'mobile.register', 'user', $user->external_id, null, [
            'email' => $user->email,
            'role' => $user->mobileRole(),
        ], $request);

        return response()->json([
            'data' => [
                'token' => $this->issueToken($user, $validated['device_name'] ?? 'Android'),
                'tokenType' => 'Bearer',
                'user' => MobilePresenter::user($user),
            ],
        ], 201);
    }

    /**
     * Удаление аккаунта из приложения. Данные скрываются сразу,
     * физическая чистка идёт по расписанию.
     */
    public function deleteAccount(Request $request, AuditLogger $audit): JsonResponse
    {
        /** @var User $user */
        $user = $request->user();

        if ($user->is_protected) {
            return $this->error(
                'protected_account',
                'Защищённую учётную запись нельзя удалить из приложения.',
                422
            );
        }

        $now = now();

        // Освобождаем почту для повторной регистрации, попытки оставляем
        // до физической чистки.
        $externalId = $user->external_id ?: (string) Str::uuid();

        EmailVerificationCode::where('email', $user->email)->delete();

        $user->forceFill([
            'email' => 'deleted+'.$externalId.'@invalid.local',
            'status' => User::STATUS_BLOCKED,
            'deletion_requested_at' => $now,
            'purge_after' => $now->copy()->addDays(30),
            'deleted_at' => $now,
        ])->save();

        $user->tokens()->delete();

        $audit->log($user, 'mobile.account_deleted', 'user', $user->external_id, null, null, $request);

        return response()->json(['message' => 'Аккаунт удалён. Данные будут очищены в течение 30 дней.']);
    }

    // Выдаёт токен Sanctum на срок из конфига.
    private function issueToken(User $user, string $deviceName): string
    {
        $expiresAt = now()->addDays((int) config('mobile.token_expiration_days', 30));

        return $user->createToken($deviceName, ['mobile'], $expiresAt)->plainTextToken;
    }

    // Ошибка в формате мобильного API.
    private function error(string $code, string $message, int $status): JsonResponse
    {
        return response()->json([
            'code' => $code,
            'message' => $message,
            'details' => null,
        ], $status);
    }
}

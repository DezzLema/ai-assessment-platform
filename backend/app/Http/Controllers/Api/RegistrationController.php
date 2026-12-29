<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\Direction;
use App\Models\EmailVerificationCode;
use App\Models\User;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Auth;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Facades\Mail;
use Illuminate\Validation\ValidationException;

class RegistrationController extends Controller
{
    // Выдаёт код подтверждения на почту, не чаще раза в минуту.
    public function requestCode(Request $request): JsonResponse
    {
        $email = strtolower(trim((string) $request->input('email')));

        $validated = validator(
            ['email' => $email],
            ['email' => ['required', 'email', 'max:255', 'unique:users,email']]
        )->validate();

        $existingCode = EmailVerificationCode::where('email', $validated['email'])->first();

        if (
            $existingCode !== null
            && $existingCode->last_sent_at->isAfter(now()->subMinute())
        ) {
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
        ];

        if (config('mobile.debug_verification_codes') && app()->environment(['local', 'testing'])) {
            $response['debugCode'] = $code;
        }

        return response()->json($response);
    }

    // Проверяет код и создаёт аккаунт, сразу логинит пользователя.
    public function verify(Request $request): JsonResponse
    {
        $email = strtolower(trim((string) $request->input('email')));

        $validated = validator(
            [
                'name' => $request->input('name'),
                'email' => $email,
                'code' => $request->input('code'),
                'password' => $request->input('password'),
                'password_confirmation' => $request->input('password_confirmation'),
                'consent' => $request->input('consent'),
                'direction_id' => $request->input('direction_id'),
                'direction_code' => $request->input('direction_code'),
            ],
            [
                'name' => ['required', 'string', 'min:3', 'max:255'],
                'email' => ['required', 'email', 'max:255'],
                'code' => ['required', 'digits:6'],
                'password' => ['required', 'string', 'min:8'],
                'password_confirmation' => ['required', 'string', 'same:password'],
                'consent' => ['accepted'],
                // UUID из мобильного справочника или id старой формы.
                'direction_id' => ['nullable'],
                'direction_code' => ['nullable', 'string', 'max:50'],
            ],
            [],
            [
                'name' => 'ФИО',
                'password_confirmation' => 'подтверждение пароля',
                'consent' => 'согласие на обработку персональных данных',
            ]
        )->validate();

        $result = DB::transaction(function () use ($validated): array {
            if (User::where('email', $validated['email'])->exists()) {
                return [
                    'error' => 'Пользователь с такой почтой уже зарегистрирован.',
                    'field' => 'email',
                ];
            }

            $verification = EmailVerificationCode::where('email', $validated['email'])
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

            $directionId = $validated['direction_id'] ?? null;
            $directionCode = $validated['direction_code'] ?? null;
            $directionProvided = $directionId !== null && $directionId !== ''
                || $directionCode !== null && $directionCode !== '';

            $direction = $this->resolveDirection($directionId, $directionCode);

            if ($directionProvided && $direction === null) {
                return [
                    'error' => 'Направление не найдено. Выберите направление из списка.',
                    'field' => 'direction_id',
                ];
            }

            $user = User::create([
                'name' => $validated['name'],
                'email' => $validated['email'],
                'password' => $validated['password'],
                'direction_id' => $direction?->id,
                'personal_data_consent_at' => now(),
            ]);

            $user->refresh();

            $user->forceFill([
                'email_verified_at' => now(),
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

        Auth::login($user);
        $request->session()->regenerate();

        return response()->json([
            'message' => 'Почта подтверждена, аккаунт создан.',
            'data' => [
                'id' => $user->id,
                'name' => $user->name,
                'email' => $user->email,
                'role' => $user->role,
                'direction' => $user->direction?->only(['id', 'name']),
            ],
        ], 201);
    }

    /**
     * Направление на регистрации: UUID, числовой id или код направления.
     */
    private function resolveDirection(mixed $directionId, ?string $directionCode): ?Direction
    {
        if ($directionId !== null && $directionId !== '') {
            if (is_array($directionId) || is_bool($directionId)) {
                return null;
            }

            return is_numeric($directionId)
                ? Direction::find((int) $directionId)
                : Direction::where('external_id', (string) $directionId)->first();
        }

        if ($directionCode !== null && $directionCode !== '') {
            return Direction::where('code', $directionCode)->first();
        }

        return null;
    }
}

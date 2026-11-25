<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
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

        return response()->json([
            'message' => 'Если адрес подходит для регистрации, код подтверждения отправлен.',
        ]);
    }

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
                'direction_id' => $request->input('direction_id'),
            ],
            [
                'name' => ['required', 'string', 'max:255'],
                'email' => ['required', 'email', 'max:255'],
                'code' => ['required', 'digits:6'],
                'password' => ['required', 'string', 'min:8', 'confirmed'],
                'direction_id' => ['nullable', 'integer', 'exists:directions,id'],
            ]
        )->validate();

        $result = DB::transaction(function () use ($validated): array {
            if (User::where('email', $validated['email'])->exists()) {
                return ['error' => 'Пользователь с такой почтой уже зарегистрирован.'];
            }

            $verification = EmailVerificationCode::where('email', $validated['email'])
                ->lockForUpdate()
                ->first();

            if ($verification === null || $verification->expires_at->isPast()) {
                return ['error' => 'Код не найден или срок его действия истёк. Запросите новый код.'];
            }

            if ($verification->attempts >= 5) {
                $verification->delete();

                return ['error' => 'Превышено число попыток. Запросите новый код.'];
            }

            if (! Hash::check($validated['code'], $verification->code_hash)) {
                $verification->increment('attempts');
                
                if ($verification->attempts >= 5) {
                    $verification->delete();
                }

                return ['error' => 'Неверный код подтверждения.'];
            }

            $user = User::create([
                'name' => $validated['name'],
                'email' => $validated['email'],
                'password' => $validated['password'],
                'direction_id' => $validated['direction_id'] ?? null,
            ]);

            $user->refresh();

            $user->forceFill([
                'email_verified_at' => now(),
            ])->save();

            $verification->delete();

            return ['user' => $user];
        });

        if (isset($result['error'])) {
            throw ValidationException::withMessages([
                'code' => [$result['error']],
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
}
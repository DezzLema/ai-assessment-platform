<?php

namespace App\Services;

use App\Models\User;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Facades\Schema;
use Illuminate\Validation\ValidationException;
use Laravel\Sanctum\PersonalAccessToken;

/**
 * Смена пароля с отзывом остальных сессий и токенов.
 * Текущая сессия остаётся рабочей, чтобы клиент не вылетел сразу.
 */
class PasswordService
{
    /**
     * Меняет пароль и разлогинивает остальные устройства.
     *
     * @throws ValidationException неверный текущий пароль
     */
    public function change(
        User $user,
        string $currentPassword,
        string $newPassword,
        ?Request $request = null
    ): void {
        if (! Hash::check($currentPassword, (string) $user->password)) {
            throw ValidationException::withMessages([
                'current_password' => ['Текущий пароль указан неверно.'],
            ]);
        }

        if (Hash::check($newPassword, (string) $user->password)) {
            throw ValidationException::withMessages([
                'password' => ['Новый пароль должен отличаться от текущего.'],
            ]);
        }

        $user->forceFill([
            'password' => Hash::make($newPassword),
            'password_changed_at' => now(),
            'failed_login_attempts' => 0,
            'locked_until' => null,
        ])->save();

        $this->revokeOtherTokens($user, $request);
        $this->revokeOtherSessions($user, $request);
    }

    // Удаляет все токены, кроме текущего.
    private function revokeOtherTokens(User $user, ?Request $request): void
    {
        $currentToken = $request?->user()?->currentAccessToken();
        // Через cookie Sanctum отдаёт TransientToken без id, тогда отзываем
        // все токены пользователя.
        $currentTokenId = $currentToken instanceof PersonalAccessToken
            ? $currentToken->getKey()
            : null;

        if ($currentTokenId === null && is_string($request?->bearerToken())) {
            // На всякий случай ищем текущий токен по значению Bearer.
            $currentTokenId = PersonalAccessToken::findToken(
                (string) $request->bearerToken()
            )?->getKey();
        }

        $query = $user->tokens();

        if ($currentTokenId !== null) {
            $query->whereKeyNot($currentTokenId);
        }

        $query->delete();
    }

    // Удаляет остальные сессии из таблицы sessions.
    private function revokeOtherSessions(User $user, ?Request $request): void
    {
        if (! Schema::hasTable('sessions')) {
            return;
        }

        $currentSessionId = $request?->hasSession() ? $request->session()->getId() : null;

        $query = DB::table('sessions')->where('user_id', $user->getKey());

        if (is_string($currentSessionId) && $currentSessionId !== '') {
            $query->where('id', '!=', $currentSessionId);
        }

        $query->delete();
    }
}

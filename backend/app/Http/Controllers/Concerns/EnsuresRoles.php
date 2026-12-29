<?php

namespace App\Http\Controllers\Concerns;

use Illuminate\Http\Request;

/**
 * Проверки ролей для API-контроллеров.
 * Роли проверяются на сервере, интерфейс лишь скрывает недоступное.
 */
trait EnsuresRoles
{
    // Требует авторизации.
    protected function ensureAuthenticated(Request $request): void
    {
        abort_if($request->user() === null, 401);
    }

    /**
     * Только сотрудник или админ.
     */
    protected function ensureManager(Request $request): void
    {
        $this->ensureAuthenticated($request);

        abort_unless($request->user()->isManager(), 403);
    }

    /**
     * Только админ.
     */
    protected function ensureAdmin(Request $request): void
    {
        $this->ensureAuthenticated($request);

        abort_unless($request->user()->isAdmin(), 403);
    }

    /**
     * Владелец ресурса или администратор.
     */
    protected function ensureOwnerOrAdmin(Request $request, int $ownerId): void
    {
        $this->ensureAuthenticated($request);

        $user = $request->user();

        abort_unless($user->isAdmin() || (int) $user->id === $ownerId, 403);
    }
}

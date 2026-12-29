<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Services\PasswordService;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

/**
 * Смена своего пароля: остальные сессии и токены отзываются.
 */
class PasswordController extends Controller
{
    public function __construct(private PasswordService $passwords) {}

    // Меняет пароль текущего пользователя.
    public function update(Request $request): JsonResponse
    {
        $validated = $request->validate([
            'current_password' => ['required', 'string'],
            'password' => ['required', 'string', 'min:8', 'confirmed'],
        ]);

        $this->passwords->change(
            $request->user(),
            $validated['current_password'],
            $validated['password'],
            $request
        );

        return response()->json([
            'message' => 'Пароль изменён. Остальные сеансы завершены.',
        ]);
    }
}

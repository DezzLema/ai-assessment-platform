<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Services\PasswordService;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;

/**
 * Смена собственного пароля (web и mobile).
 *
 * После смены отзываются все остальные токены и сессии, текущая — остаётся.
 */
class PasswordController extends Controller
{
    public function __construct(private PasswordService $passwords) {}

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

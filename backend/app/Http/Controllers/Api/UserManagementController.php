<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\User;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Validation\Rule;
use Illuminate\Validation\ValidationException;

class UserManagementController extends Controller
{
    public function index(Request $request): JsonResponse
    {
        $this->ensureAdmin($request);

        $users = User::query()
            ->with('direction:id,name')
            ->orderBy('name')
            ->get([
                'id',
                'name',
                'email',
                'role',
                'direction_id',
                'email_verified_at',
                'created_at',
            ]);

        return response()->json(['data' => $users]);
    }

    public function updateRole(Request $request, User $user): JsonResponse
    {
        $this->ensureAdmin($request);

        $validated = $request->validate([
            'role' => [
                'required',
                'string',
                Rule::in([
                    User::ROLE_USER,
                    User::ROLE_STAFF,
                    User::ROLE_ADMIN,
                ]),
            ],
        ]);

        if ($user->is($request->user())) {
            throw ValidationException::withMessages([
                'role' => ['Нельзя изменить собственную роль.'],
            ]);
        }

        if (
            $user->role === User::ROLE_ADMIN
            && $validated['role'] !== User::ROLE_ADMIN
            && User::where('role', User::ROLE_ADMIN)->count() <= 1
        ) {
            throw ValidationException::withMessages([
                'role' => ['Нельзя снять роль с последнего администратора.'],
            ]);
        }

        $user->forceFill(['role' => $validated['role']])->save();

        return response()->json([
            'data' => $user->only(['id', 'name', 'email', 'role']),
        ]);
    }

    private function ensureAdmin(Request $request): void
    {
        abort_unless($request->user()?->role === User::ROLE_ADMIN, 403);
    }
}
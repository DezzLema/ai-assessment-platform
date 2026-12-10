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
            ->whereNull('deleted_at')
            ->orderBy('name')
            ->get([
                'id',
                'name',
                'email',
                'role',
                'status',
                'is_protected',
                'direction_id',
                'email_verified_at',
                'last_login_at',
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

        if ($user->is_protected && $validated['role'] !== User::ROLE_ADMIN) {
            throw ValidationException::withMessages([
                'role' => ['Нельзя понизить защищённого администратора.'],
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

    public function store(Request $request): JsonResponse
    {
        $this->ensureAdmin($request);

        $validated = $request->validate([
            'name' => ['required', 'string', 'min:3', 'max:300'],
            'email' => ['required', 'email', 'max:320', 'unique:users,email'],
            'password' => ['required', 'string', 'min:8'],
            'role' => ['required', Rule::in([
                User::ROLE_USER,
                User::ROLE_STAFF,
                User::ROLE_ADMIN,
            ])],
            'direction_id' => ['nullable', 'integer', 'exists:directions,id'],
        ]);

        $user = new User();
        $user->forceFill([
            'name' => trim($validated['name']),
            'email' => strtolower(trim($validated['email'])),
            'password' => $validated['password'],
            'direction_id' => $validated['direction_id'] ?? null,
            'role' => $validated['role'],
            'status' => User::STATUS_ACTIVE,
            'email_verified_at' => now(),
            'created_by' => $request->user()?->id,
        ]);
        $user->save();
        $user->ensureExternalId();

        return response()->json([
            'data' => $user->only(['id', 'name', 'email', 'role', 'direction_id']),
        ], 201);
    }

    public function destroy(Request $request, User $user): JsonResponse
    {
        $this->ensureAdmin($request);

        if ($user->is($request->user())) {
            throw ValidationException::withMessages([
                'user' => ['Нельзя удалить собственную учётную запись.'],
            ]);
        }

        if ($user->is_protected) {
            throw ValidationException::withMessages([
                'user' => ['Защищённого администратора удалить нельзя.'],
            ]);
        }

        if (
            $user->role === User::ROLE_ADMIN
            && User::where('role', User::ROLE_ADMIN)->whereNull('deleted_at')->count() <= 1
        ) {
            throw ValidationException::withMessages([
                'user' => ['Нельзя удалить последнего администратора.'],
            ]);
        }

        $user->forceFill([
            'status' => User::STATUS_BLOCKED,
            'deleted_at' => now(),
        ])->save();
        $user->tokens()->delete();

        return response()->json(['message' => 'Пользователь удалён.']);
    }

    private function ensureAdmin(Request $request): void
    {
        abort_unless($request->user()?->role === User::ROLE_ADMIN, 403);
    }
}
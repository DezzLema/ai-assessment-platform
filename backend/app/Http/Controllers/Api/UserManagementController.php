<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Concerns\EnsuresRoles;
use App\Http\Controllers\Controller;
use App\Models\Direction;
use App\Models\User;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Validation\Rule;
use Illuminate\Validation\ValidationException;

/**
 * Управление пользователями из веб-админки.
 * Список видят админ и преподаватель, остальное — только админ.
 */
class UserManagementController extends Controller
{
    use EnsuresRoles;

    // Список пользователей.
    public function index(Request $request): JsonResponse
    {
        $this->ensureManager($request);

        $search = trim((string) $request->query('search', ''));
        $operator = User::query()->getConnection()->getDriverName() === 'pgsql' ? 'ILIKE' : 'LIKE';
        $needle = '%'.$search.'%';

        $users = User::query()
            ->with('direction:id,name')
            ->whereNull('deleted_at')
            ->when($search !== '', function ($query) use ($operator, $needle): void {
                $query->where(function ($query) use ($operator, $needle): void {
                    $query->whereRaw("name {$operator} ?", [$needle])
                        ->orWhereRaw("email {$operator} ?", [$needle])
                        ->orWhereRaw("role {$operator} ?", [$needle]);
                });
            })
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

    // Меняет роль с проверками на себя, защищённого и последнего админа.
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

    /**
     * Меняет ФИО и направление пользователя.
     */
    public function update(Request $request, User $user): JsonResponse
    {
        $this->ensureAdmin($request);

        $validated = $request->validate([
            'name' => ['sometimes', 'string', 'min:3', 'max:300'],
            'direction_id' => ['sometimes', 'nullable'],
        ]);

        if ($validated === []) {
            throw ValidationException::withMessages([
                'user' => ['Укажите хотя бы одно поле для изменения.'],
            ]);
        }

        if (array_key_exists('name', $validated)) {
            $user->name = trim($validated['name']);
        }

        if (array_key_exists('direction_id', $validated)) {
            $user->direction_id = $this->resolveDirectionId($validated['direction_id']);
        }

        $user->save();

        return response()->json([
            'data' => $user->only(['id', 'name', 'email', 'role', 'direction_id']),
        ]);
    }

    // Создаёт пользователя из админки.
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

        $user = new User;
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

    // Мягко удаляет пользователя: блокирует и снимает токены.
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

    // Понимает и числовой id, и UUID направления.
    private function resolveDirectionId(mixed $value): ?int
    {
        if ($value === null || $value === '') {
            return null;
        }

        if (is_array($value) || is_bool($value)) {
            throw ValidationException::withMessages([
                'direction_id' => ['Направление не найдено.'],
            ]);
        }

        if (is_numeric($value)) {
            $direction = Direction::find((int) $value);
        } else {
            $direction = Direction::where('external_id', (string) $value)->first();
        }

        if ($direction === null) {
            throw ValidationException::withMessages([
                'direction_id' => ['Направление не найдено.'],
            ]);
        }

        return (int) $direction->id;
    }
}

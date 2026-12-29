<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Concerns\EnsuresRoles;
use App\Http\Controllers\Controller;
use App\Models\Direction;
use App\Models\User;
use App\Support\AuditLogger;
use App\Support\MobilePresenter;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Hash;
use Illuminate\Validation\Rule;
use Illuminate\Validation\ValidationException;

/**
 * Управление пользователями в мобильной админке.
 */
class MobileUserController extends Controller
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
            ->with('direction')
            ->whereNull('deleted_at')
            ->when($search !== '', function ($query) use ($operator, $needle): void {
                $query->where(function ($query) use ($operator, $needle): void {
                    $query->whereRaw("name {$operator} ?", [$needle])
                        ->orWhereRaw("email {$operator} ?", [$needle])
                        ->orWhereRaw("role {$operator} ?", [$needle]);
                });
            })
            ->orderBy('name')
            ->get();

        return response()->json([
            'data' => $users
                ->map(fn (User $user): array => MobilePresenter::user($user))
                ->all(),
        ]);
    }

    // Создаёт пользователя, id можно прислать с клиента для офлайна.
    public function store(Request $request, AuditLogger $audit): JsonResponse
    {
        $this->ensureAdmin($request);

        $validated = $request->validate([
            'id' => ['nullable', 'uuid'],
            'full_name' => ['required', 'string', 'min:3', 'max:300'],
            'email' => ['required', 'email', 'max:320', 'unique:users,email'],
            'password' => ['required', 'string', 'min:8'],
            'role' => ['required', Rule::in(['student', 'teacher', 'admin'])],
            'direction_id' => ['nullable', 'uuid'],
            'direction_code' => ['nullable', 'string', 'max:50'],
        ]);

        $direction = $this->resolveDirection(
            $validated['direction_id'] ?? null,
            $validated['direction_code'] ?? null
        );

        if ($validated['role'] === 'student' && $direction === null) {
            throw ValidationException::withMessages([
                'direction_id' => ['Для студента выберите направление.'],
            ]);
        }

        $user = new User;
        $user->forceFill([
            'external_id' => $validated['id'] ?? null,
            'name' => trim($validated['full_name']),
            'email' => strtolower(trim($validated['email'])),
            'password' => Hash::make($validated['password']),
            'role' => User::roleFromMobile($validated['role']),
            'status' => User::STATUS_ACTIVE,
            'direction_id' => $direction?->id,
            'email_verified_at' => now(),
            'created_by' => $request->user()?->id,
        ]);
        $user->save();
        $user->ensureExternalId();

        $audit->log(
            $request->user(),
            'mobile.user.created',
            'user',
            $user->external_id,
            null,
            ['email' => $user->email, 'role' => $user->mobileRole()],
            $request
        );

        return response()->json(['data' => MobilePresenter::user($user->refresh())], 201);
    }

    // Обновляет пользователя и пишет аудит.
    public function update(Request $request, string $externalId, AuditLogger $audit): JsonResponse
    {
        $this->ensureAdmin($request);

        $user = User::where('external_id', $externalId)->firstOrFail();

        $validated = $request->validate([
            'full_name' => ['sometimes', 'string', 'min:3', 'max:300'],
            'role' => ['sometimes', Rule::in(['student', 'teacher', 'admin'])],
            'status' => ['sometimes', Rule::in([User::STATUS_ACTIVE, User::STATUS_BLOCKED])],
            'direction_id' => ['sometimes', 'nullable', 'uuid'],
            'direction_code' => ['sometimes', 'nullable', 'string', 'max:50'],
            'password' => ['sometimes', 'string', 'min:8'],
        ]);

        $before = [
            'fullName' => $user->name,
            'role' => $user->mobileRole(),
            'status' => $user->status,
        ];

        if (array_key_exists('role', $validated)) {
            if ($user->is($request->user()) && $validated['role'] !== $user->mobileRole()) {
                throw ValidationException::withMessages([
                    'role' => ['Нельзя изменить собственную роль.'],
                ]);
            }

            if ($user->is_protected && $validated['role'] !== 'admin') {
                throw ValidationException::withMessages([
                    'role' => ['Нельзя понизить защищённого администратора.'],
                ]);
            }

            if (
                $user->role === User::ROLE_ADMIN
                && $validated['role'] !== 'admin'
                && User::where('role', User::ROLE_ADMIN)->whereNull('deleted_at')->count() <= 1
            ) {
                throw ValidationException::withMessages([
                    'role' => ['Нельзя снять роль с последнего администратора.'],
                ]);
            }

            $user->role = User::roleFromMobile($validated['role']);
        }

        if (array_key_exists('full_name', $validated)) {
            $user->name = trim($validated['full_name']);
        }

        if (array_key_exists('status', $validated)) {
            $user->status = $validated['status'];
        }

        if (array_key_exists('direction_id', $validated) || array_key_exists('direction_code', $validated)) {
            $user->direction_id = $this->resolveDirection(
                $validated['direction_id'] ?? null,
                $validated['direction_code'] ?? null
            )?->id;
        }

        if (array_key_exists('password', $validated)) {
            $user->password = Hash::make($validated['password']);
            $user->password_changed_at = now();
        }

        $user->save();

        if ($user->status === User::STATUS_BLOCKED) {
            $user->tokens()->delete();
        }

        $audit->log($request->user(), 'mobile.user.updated', 'user', $user->external_id, $before, [
            'fullName' => $user->name,
            'role' => $user->mobileRole(),
            'status' => $user->status,
        ], $request);

        return response()->json(['data' => MobilePresenter::user($user->refresh())]);
    }

    // Мягко удаляет пользователя: блокирует и снимает токены.
    public function destroy(Request $request, string $externalId, AuditLogger $audit): JsonResponse
    {
        $this->ensureAdmin($request);

        $user = User::where('external_id', $externalId)->firstOrFail();

        if ($user->is($request->user())) {
            return $this->error('cannot_delete_self', 'Нельзя удалить собственную учётную запись.');
        }

        if ($user->is_protected) {
            return $this->error('protected_account', 'Защищённого администратора удалить нельзя.');
        }

        if (
            $user->role === User::ROLE_ADMIN
            && User::where('role', User::ROLE_ADMIN)->whereNull('deleted_at')->count() <= 1
        ) {
            return $this->error('last_admin', 'Нельзя удалить последнего администратора.');
        }

        $user->forceFill([
            'status' => User::STATUS_BLOCKED,
            'deleted_at' => now(),
        ])->save();
        $user->tokens()->delete();

        $audit->log($request->user(), 'mobile.user.deleted', 'user', $user->external_id, [
            'email' => $user->email,
            'role' => $user->mobileRole(),
        ], null, $request);

        return response()->json(['message' => 'Пользователь удалён.']);
    }

    // Направление по UUID или коду.
    private function resolveDirection(?string $externalId, ?string $code): ?Direction
    {
        if ($externalId !== null) {
            $direction = Direction::where('external_id', $externalId)->first();
        } elseif ($code !== null) {
            $direction = Direction::where('code', $code)->first();
        } else {
            return null;
        }

        if ($direction === null) {
            throw ValidationException::withMessages([
                'direction_id' => ['Направление не найдено.'],
            ]);
        }

        return $direction;
    }

    // Ошибка в формате мобильного API.
    private function error(string $code, string $message): JsonResponse
    {
        return response()->json(['code' => $code, 'message' => $message, 'details' => null], 422);
    }
}

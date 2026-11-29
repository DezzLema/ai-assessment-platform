<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\Subject;
use App\Models\User;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Validation\ValidationException;

class SubjectController extends Controller
{
    public function index(Request $request): JsonResponse
    {
        $this->ensureAdmin($request);

        return response()->json([
            'data' => Subject::query()
                ->orderBy('name')
                ->get(),
        ]);
    }

    public function store(Request $request): JsonResponse
    {
        $this->ensureAdmin($request);

        $validated = $request->validate([
            'name' => ['required', 'string', 'max:255'],
            'description' => ['nullable', 'string', 'max:10000'],
            'is_active' => ['sometimes', 'boolean'],
            'max_attempts' => ['nullable', 'integer', 'min:1'],
        ]);

        $subject = Subject::create($validated);

        return response()->json(['data' => $subject], 201);
    }

    public function update(Request $request, Subject $subject): JsonResponse
    {
        $this->ensureAdmin($request);

        $validated = $request->validate([
            'name' => ['sometimes', 'required', 'string', 'max:255'],
            'description' => ['sometimes', 'nullable', 'string', 'max:10000'],
            'is_active' => ['sometimes', 'boolean'],
            'max_attempts' => ['sometimes', 'nullable', 'integer', 'min:1'],
        ]);

        if ($validated === []) {
            throw ValidationException::withMessages([
                'subject' => ['Укажите хотя бы одно поле для изменения.'],
            ]);
        }

        $subject->update($validated);

        return response()->json(['data' => $subject->refresh()]);
    }

    public function destroy(Request $request, Subject $subject): JsonResponse
    {
        $this->ensureAdmin($request);

        if ($subject->attempts()->exists()) {
            throw ValidationException::withMessages([
                'subject' => ['У предмета уже есть попытки. Вместо удаления деактивируйте его.'],
            ]);
        }

        $subject->delete();

        return response()->json(['message' => 'Предмет удалён.']);
    }

    private function ensureAdmin(Request $request): void
    {
        abort_unless($request->user()?->role === User::ROLE_ADMIN, 403);
    }
}
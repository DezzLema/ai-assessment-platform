<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\AssessmentAttempt;
use App\Models\Subject;
use App\Models\User;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;

class AssessmentAttemptController extends Controller
{
    public function subjects(): JsonResponse
    {
        $subjects = Subject::query()
            ->where('is_active', true)
            ->orderBy('name')
            ->get(['id', 'name', 'description', 'max_attempts']);

        return response()->json(['data' => $subjects]);
    }

    public function index(Request $request): JsonResponse
    {
        $canViewAllAttempts = $this->canViewAllAttempts($request);

        $attempts = AssessmentAttempt::query()
            ->with('subject:id,name')
            ->when(
                $canViewAllAttempts,
                fn ($query) => $query->with('user:id,name,email')
            )
            ->when(
                ! $canViewAllAttempts,
                fn ($query) => $query->where('user_id', $request->user()->id)
            )
            ->orderByDesc('started_at')
            ->get([
                'id',
                'user_id',
                'subject_id',
                'status',
                'started_at',
                'completed_at',
                'result',
            ]);

        return response()->json(['data' => $attempts]);
    }

    public function store(Request $request, Subject $subject): JsonResponse
    {
        abort_unless($subject->is_active, 404);

        $attempt = $request->user()->assessmentAttempts()->create([
            'subject_id' => $subject->id,
            'status' => 'in_progress',
            'started_at' => now(),
        ]);

        $attempt->load('subject:id,name');

        return response()->json(['data' => $attempt], 201);
    }

    public function show(Request $request, int $attemptId): JsonResponse
    {
        $canViewAllAttempts = $this->canViewAllAttempts($request);

        $relations = [
            'subject:id,name',
            'messages:id,assessment_attempt_id,role,content,metadata,created_at',
        ];

        if ($canViewAllAttempts) {
            $relations[] = 'user:id,name,email';
        }

        $query = AssessmentAttempt::query()
            ->with($relations)
            ->when(
                ! $canViewAllAttempts,
                fn ($query) => $query->where('user_id', $request->user()->id)
            );

        $attempt = $query->findOrFail($attemptId);

        return response()->json(['data' => $attempt]);
    }

    public function storeMessage(Request $request, int $attemptId): JsonResponse
    {
        $validated = $request->validate([
            'content' => ['required', 'string', 'max:10000'],
        ]);

        $message = DB::transaction(function () use ($request, $attemptId, $validated) {
            $attempt = $request->user()
                ->assessmentAttempts()
                ->lockForUpdate()
                ->findOrFail($attemptId);

            abort_unless(
                $attempt->status === 'in_progress',
                422,
                'Попытка уже завершена.'
            );

            return $attempt->messages()->create([
                'role' => 'user',
                'content' => $validated['content'],
            ]);
        });

        return response()->json(['data' => $message], 201);
    }

    public function complete(Request $request, int $attemptId): JsonResponse
    {
        $attempt = DB::transaction(function () use ($request, $attemptId) {
            $attempt = $request->user()
                ->assessmentAttempts()
                ->lockForUpdate()
                ->findOrFail($attemptId);

            abort_unless(
                $attempt->status === 'in_progress',
                422,
                'Попытка уже завершена.'
            );

            $attempt->forceFill([
                'status' => 'completed',
                'completed_at' => now(),
            ])->save();

            return $attempt->load('subject:id,name');
        });

        return response()->json(['data' => $attempt]);
    }

    private function canViewAllAttempts(Request $request): bool
    {
        return in_array(
            $request->user()->role,
            [User::ROLE_ADMIN, User::ROLE_STAFF],
            true
        );
    }
}
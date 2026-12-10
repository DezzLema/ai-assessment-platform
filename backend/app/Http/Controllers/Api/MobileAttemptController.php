<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\AssessmentAttempt;
use App\Models\Subject;
use App\Models\User;
use App\Support\AuditLogger;
use App\Support\MobilePresenter;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Carbon;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Str;
use Illuminate\Validation\Rule;
use Illuminate\Validation\ValidationException;

/**
 * Попытки, которые студент прошёл в Android-приложении.
 *
 * Клиент присылает уже готовый снимок попытки (вопросы, ответы, оценки,
 * лог диалога). Сервер не пересчитывает баллы в этой итерации, но сохраняет
 * их в общих таблицах, поэтому веб-админка сразу видит результат и диалог.
 */
class MobileAttemptController extends Controller
{
    public function index(Request $request): JsonResponse
    {
        /** @var User $user */
        $user = $request->user();
        $limit = min((int) $request->query('limit', 100), 500);

        $attempts = AssessmentAttempt::query()
            ->with(['subject', 'user'])
            ->when(! $user->isManager(), fn ($query) => $query->where('user_id', $user->id))
            ->when(
                $request->query('subject_id'),
                function ($query, $subjectExternalId): void {
                    $subject = Subject::where('external_id', (string) $subjectExternalId)->first();

                    $query->where('subject_id', $subject?->id ?? 0);
                }
            )
            ->when(
                $request->query('status'),
                fn ($query, $status) => $query->where('status', (string) $status)
            )
            ->orderByDesc('started_at')
            ->limit($limit)
            ->get();

        return response()->json([
            'data' => $attempts
                ->map(fn (AssessmentAttempt $attempt): array => MobilePresenter::attempt($attempt))
                ->all(),
        ]);
    }

    public function show(Request $request, string $externalId): JsonResponse
    {
        /** @var User $user */
        $user = $request->user();

        $attempt = AssessmentAttempt::query()
            ->with(['subject', 'user', 'messages'])
            ->where('external_id', $externalId)
            ->when(! $user->isManager(), fn ($query) => $query->where('user_id', $user->id))
            ->firstOrFail();

        return response()->json(['data' => MobilePresenter::attempt($attempt, true)]);
    }

    public function store(Request $request, AuditLogger $audit): JsonResponse
    {
        /** @var User $user */
        $user = $request->user();

        $validated = $request->validate([
            'id' => ['required', 'uuid'],
            'subject_id' => ['required', 'uuid'],
            'assessment_id' => ['nullable', 'uuid'],
            'attempt_number' => ['nullable', 'integer', 'min:1'],
            'status' => ['required', Rule::in([
                'in_progress',
                'submitted',
                'grading',
                'graded',
                'expired',
                'abandoned',
            ])],
            'started_at' => ['required', 'date'],
            'expires_at' => ['required', 'date'],
            'submitted_at' => ['nullable', 'date'],
            'finished_at' => ['nullable', 'date'],
            'duration_seconds' => ['nullable', 'integer', 'min:0'],
            'earned_points' => ['nullable', 'numeric', 'min:0'],
            'max_points' => ['nullable', 'numeric', 'min:0'],
            'percent' => ['nullable', 'numeric', 'min:0', 'max:100'],
            'grade_code' => ['nullable', 'string', 'max:10'],
            'needs_review' => ['nullable', 'boolean'],
            'source' => ['nullable', Rule::in(['android', 'ios', 'web'])],
            'settings' => ['nullable', 'array'],
            'result' => ['nullable', 'array'],
            'messages' => ['nullable', 'array', 'max:5000'],
            'messages.*.id' => ['nullable', 'uuid'],
            'messages.*.sequence' => ['nullable', 'integer', 'min:0'],
            'messages.*.role' => ['required', Rule::in(['user', 'assistant', 'system'])],
            'messages.*.message_type' => ['nullable', Rule::in(['question', 'answer', 'feedback', 'system'])],
            'messages.*.question_id' => ['nullable', 'uuid'],
            'messages.*.content' => ['nullable', 'string', 'max:100000'],
            'messages.*.content_format' => ['nullable', Rule::in(['text', 'markdown', 'json'])],
            'messages.*.metadata' => ['nullable', 'array'],
        ]);

        $subject = Subject::where('external_id', $validated['subject_id'])->first();

        if ($subject === null) {
            throw ValidationException::withMessages([
                'subject_id' => ['Предмет не найден.'],
            ]);
        }

        $attempt = AssessmentAttempt::where('external_id', $validated['id'])
            ->where('user_id', $user->id)
            ->first();

        if (
            $attempt !== null
            && $attempt->subject_id !== $subject->id
        ) {
            throw ValidationException::withMessages([
                'subject_id' => ['Попытка уже привязана к другому предмету.'],
            ]);
        }

        $isNew = $attempt === null;
        $attempt ??= new AssessmentAttempt();

        DB::transaction(function () use (
            $attempt,
            $validated,
            $subject,
            $user,
            $isNew
        ): void {
            $finishedAt = isset($validated['finished_at'])
                ? Carbon::parse($validated['finished_at'])
                : (isset($validated['submitted_at'])
                    ? Carbon::parse($validated['submitted_at'])
                    : null);

            $attempt->forceFill([
                'external_id' => $validated['id'],
                'user_id' => $user->id,
                'subject_id' => $subject->id,
                'status' => $validated['status'],
                'attempt_number' => $validated['attempt_number'] ?? 1,
                'started_at' => Carbon::parse($validated['started_at']),
                'expires_at' => Carbon::parse($validated['expires_at']),
                'submitted_at' => isset($validated['submitted_at'])
                    ? Carbon::parse($validated['submitted_at'])
                    : null,
                'finished_at' => $finishedAt,
                'completed_at' => $finishedAt,
                'duration_seconds' => $validated['duration_seconds'] ?? null,
                'earned_points' => $validated['earned_points'] ?? null,
                'max_points' => $validated['max_points'] ?? null,
                'percent' => $validated['percent'] ?? null,
                'grade_code' => $validated['grade_code'] ?? null,
                'needs_review' => $validated['needs_review'] ?? false,
                'settings' => $validated['settings'] ?? null,
                'result' => $validated['result'] ?? null,
                'source' => $validated['source'] ?? 'android',
            ])->save();

            $attempt->messages()->delete();

            foreach (array_values($validated['messages'] ?? []) as $index => $message) {
                $attempt->messages()->create([
                    'external_id' => $message['id'] ?? (string) Str::uuid(),
                    'sequence' => $message['sequence'] ?? $index + 1,
                    'role' => $message['role'],
                    'message_type' => $message['message_type'] ?? 'feedback',
                    'question_external_id' => $message['question_id'] ?? null,
                    'content' => (string) ($message['content'] ?? ''),
                    'content_format' => $message['content_format'] ?? 'text',
                    'metadata' => $message['metadata'] ?? null,
                ]);
            }
        });

        $audit->log(
            $user,
            $isNew ? 'mobile.attempt.uploaded' : 'mobile.attempt.updated',
            'attempt',
            $validated['id'],
            null,
            [
                'subject' => $subject->external_id,
                'percent' => $validated['percent'] ?? null,
                'grade' => $validated['grade_code'] ?? null,
            ],
            $request
        );

        $attempt = $attempt->refresh()->load(['subject', 'user', 'messages']);

        return response()->json([
            'data' => MobilePresenter::attempt($attempt, true),
        ], $isNew ? 201 : 200);
    }

    public function destroy(Request $request, string $externalId): JsonResponse
    {
        /** @var User $user */
        $user = $request->user();

        $attempt = AssessmentAttempt::where('external_id', $externalId)
            ->when(! $user->isManager(), fn ($query) => $query->where('user_id', $user->id))
            ->firstOrFail();

        $attempt->delete();

        return response()->json(['message' => 'Попытка удалена.']);
    }
}

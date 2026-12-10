<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\AssessmentAttempt;
use App\Models\MaterialChunk;
use App\Models\Subject;
use App\Models\User;
use App\Services\AiAgentClient;
use Illuminate\Http\Client\ConnectionException;
use Illuminate\Http\Client\RequestException;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;

class AssessmentAttemptController extends Controller
{
    public function subjects(): JsonResponse
    {
        /*
         * Те же условия, что и в `/api/mobile/bootstrap` для студента:
         * иначе предмет, отправленный в архив (status = archived) без
         * is_active = false, остаётся в веб-каталоге, но исчезает на
         * Android/iOS — и клиенты расходятся в том, что «есть».
         */
        $subjects = Subject::query()
            ->where('is_active', true)
            ->where('status', 'published')
            ->whereNull('deleted_at')
            ->orderBy('name')
            ->get([
                'id',
                'external_id',
                'assessment_external_id',
                'name',
                'description',
                'max_attempts',
                'available_until',
                'duration_minutes',
                'questions_count',
            ]);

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
                'external_id',
                'user_id',
                'subject_id',
                'status',
                'attempt_number',
                'started_at',
                'completed_at',
                'finished_at',
                'earned_points',
                'max_points',
                'percent',
                'grade_code',
                'needs_review',
                'source',
                'result',
            ]);

        return response()->json(['data' => $attempts]);
    }

    public function store(
        Request $request,
        Subject $subject,
        AiAgentClient $aiAgent
    ): JsonResponse {
        abort_unless($subject->is_active && $subject->status === 'published', 404);

        $question = null;
        $questionChunkId = null;

        $hasMaterialChunks = $subject->materialChunks()->exists();

        if ($hasMaterialChunks) {
            $chunks = $subject->materialChunks()
                ->where('eligible', true)
                ->inRandomOrder()
                ->get();

            abort_if(
                $chunks->isEmpty(),
                422,
                'В учебном материале не найдено фрагментов для создания вопроса.'
            );

            foreach ($chunks as $chunk) {
                try {
                    $result = $aiAgent->generateQuestion([
                        'chunk' => $chunk->text,
                        'existing' => [],
                    ]);
                } catch (ConnectionException|RequestException) {
                    abort(503, 'ИИ-сервис временно недоступен. Попробуйте позже.');
                }

                $generatedQuestion = $result['data']['question'] ?? null;

                if (
                    ($result['data']['status'] ?? null) === 'generated'
                    && is_array($generatedQuestion)
                    && is_string($generatedQuestion['question'] ?? null)
                    && is_array($generatedQuestion['points'] ?? null)
                    && count($generatedQuestion['points']) >= 2
                ) {
                    $question = $generatedQuestion;
                    $questionChunkId = $chunk->id;
                    break;
                }
            }

            abort_if(
                $question === null,
                503,
                'Не удалось создать вопрос по материалу. Попробуйте начать попытку позже.'
            );
        }

        $attempt = DB::transaction(function () use (
            $request,
            $subject,
            $question,
            $questionChunkId
        ): AssessmentAttempt {
            $attempt = $request->user()->assessmentAttempts()->create([
                'subject_id' => $subject->id,
                'status' => 'in_progress',
                'started_at' => now(),
            ]);

            if ($question !== null) {
                $attempt->messages()->create([
                    'role' => 'assistant',
                    'content' => $question['question'],
                    'metadata' => [
                        'question' => $question,
                        'chunk_id' => $questionChunkId,
                    ],
                ]);
            }

            return $attempt->load([
                'subject:id,name',
                'messages:id,assessment_attempt_id,role,content,metadata,created_at',
            ]);
        });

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

    public function storeMessage(
        Request $request,
        int $attemptId,
        AiAgentClient $aiAgent
    ): JsonResponse {
        $validated = $request->validate([
            'content' => ['required', 'string', 'max:10000'],
        ]);

        $attempt = $request->user()
            ->assessmentAttempts()
            ->with('messages')
            ->findOrFail($attemptId);

        abort_unless(
            $attempt->status === 'in_progress',
            422,
            'Попытка уже завершена.'
        );

        $questionMessage = $attempt->messages->first(
            fn ($message): bool =>
                $message->role === 'assistant'
                && is_array($message->metadata)
                && is_array($message->metadata['question'] ?? null)
        );

        if ($questionMessage === null) {
            $message = DB::transaction(function () use (
                $request,
                $attemptId,
                $validated
            ) {
                $lockedAttempt = $request->user()
                    ->assessmentAttempts()
                    ->lockForUpdate()
                    ->findOrFail($attemptId);

                abort_unless(
                    $lockedAttempt->status === 'in_progress',
                    422,
                    'Попытка уже завершена.'
                );

                return $lockedAttempt->messages()->create([
                    'role' => 'user',
                    'content' => $validated['content'],
                ]);
            });

            return response()->json(['data' => $message], 201);
        }

        $hasPreviousAnswer = $attempt->messages
            ->contains(fn ($message): bool => $message->role === 'user');

        abort_if(
            $hasPreviousAnswer,
            422,
            'Ответ на вопрос уже отправлен.'
        );

        $question = $questionMessage->metadata['question'];

        try {
            $gradeResponse = $aiAgent->gradeAnswer([
                'question' => $question,
                'answer' => $validated['content'],
            ]);
        } catch (ConnectionException|RequestException) {
            abort(503, 'Сервис оценки временно недоступен. Попробуйте позже.');
        }

        $grade = $gradeResponse['data'] ?? null;

        abort_unless(
            is_array($grade),
            503,
            'Сервис оценки вернул некорректный ответ.'
        );

        $result = DB::transaction(function () use (
            $request,
            $attemptId,
            $validated,
            $grade
        ): array {
            $lockedAttempt = $request->user()
                ->assessmentAttempts()
                ->lockForUpdate()
                ->findOrFail($attemptId);

            abort_unless(
                $lockedAttempt->status === 'in_progress',
                422,
                'Попытка уже завершена.'
            );

            abort_if(
                $lockedAttempt->messages()->where('role', 'user')->exists(),
                422,
                'Ответ на вопрос уже отправлен.'
            );

            $userMessage = $lockedAttempt->messages()->create([
                'role' => 'user',
                'content' => $validated['content'],
            ]);

            $score = $grade['score'] ?? null;
            $comment = trim((string) ($grade['comment'] ?? ''));

            if ($comment === '') {
                $comment = is_numeric($score)
                    ? 'Ответ проверен. Результат: '.round((float) $score * 100).'%.'
                    : 'Ответ отправлен преподавателю на проверку.';
            }

            $assistantMessage = $lockedAttempt->messages()->create([
                'role' => 'assistant',
                'content' => $comment,
                'metadata' => [
                    'grade' => $grade,
                ],
            ]);

            $lockedAttempt->forceFill([
                'status' => 'completed',
                'completed_at' => now(),
                'result' => $grade,
            ])->save();

            return [
                'user_message' => $userMessage,
                'assistant_message' => $assistantMessage,
                'result' => $grade,
            ];
        });

        return response()->json([
            'data' => $result['user_message'],
            'assistant_message' => $result['assistant_message'],
            'result' => $result['result'],
        ], 201);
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
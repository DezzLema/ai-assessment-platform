<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\Assessment;
use App\Models\AssessmentAttempt;
use App\Models\AttemptQuestion;
use App\Models\Question;
use App\Models\Subject;
use App\Models\User;
use App\Services\AssessmentService;
use App\Services\AttemptScoringService;
use App\Services\AttemptService;
use App\Support\AttemptPresenter;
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
 * Попытки мобильных клиентов (docs/exam-flow.md §5).
 *
 * Предпочтительный путь — серверный экзамен: вопросы выбирает сервер,
 * баллы считает сервер. Старый офлайн-снимок сохранён, но полностью
 * пересчитывается на сервере: клиентские баллы игнорируются.
 */
class MobileAttemptController extends Controller
{
    public function index(Request $request): JsonResponse
    {
        /** @var User $user */
        $user = $request->user();
        $limit = min(max((int) $request->query('limit', 100), 1), 500);

        $attempts = AssessmentAttempt::query()
            ->with(['subject', 'user'])
            ->when(! $user->isManager(), fn ($query) => $query->where('user_id', $user->id))
            ->when(
                $user->isManager() && $request->filled('user_id'),
                fn ($query) => $query->where(
                    'user_id',
                    $this->resolveUserId((string) $request->query('user_id'))
                )
            )
            ->when(
                $request->query('subject_id'),
                function ($query, $subjectExternalId): void {
                    $subject = Subject::where('external_id', (string) $subjectExternalId)->first();

                    $query->where('subject_id', $subject?->id ?? 0);
                }
            )
            ->when(
                $request->query('assessment_id'),
                function ($query, $assessmentExternalId): void {
                    $assessment = Assessment::where('external_id', (string) $assessmentExternalId)->first();

                    $query->where('assessment_id', $assessment?->id ?? 0);
                }
            )
            ->when(
                $request->query('status'),
                fn ($query, $status) => $query->where('status', (string) $status)
            )
            ->when(
                $request->query('direction_id'),
                function ($query, $directionExternalId): void {
                    $query->whereHas('user.direction', fn ($directionQuery) => $directionQuery
                        ->where('external_id', (string) $directionExternalId));
                }
            )
            ->when(
                $request->query('student_id'),
                fn ($query, $studentExternalId) => $query->where(
                    'user_id',
                    $this->resolveUserId((string) $studentExternalId)
                )
            )
            ->when(
                $request->query('from'),
                fn ($query, $from) => $query->where(
                    'started_at',
                    '>=',
                    Carbon::parse((string) $from)->startOfDay()
                )
            )
            ->when(
                $request->query('to'),
                fn ($query, $to) => $query->where(
                    'started_at',
                    '<=',
                    Carbon::parse((string) $to)->endOfDay()
                )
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

    public function show(
        Request $request,
        string $externalId,
        AttemptService $attempts
    ): JsonResponse {
        $attempt = $this->findAttempt($request, $externalId);
        $attempt = $attempts->expireIfNeeded($attempt);

        return response()->json(['data' => AttemptPresenter::attempt($attempt)]);
    }

    /**
     * Серверный старт попытки: вопросы выбирает сервер (docs/exam-flow.md §5.1).
     */
    public function start(
        Request $request,
        AttemptService $attempts,
        AssessmentService $assessments
    ): JsonResponse {
        $validated = $request->validate([
            'subject_id' => ['required', 'uuid'],
            'assessment_id' => ['sometimes', 'nullable', 'uuid'],
        ]);

        $subject = Subject::where('external_id', $validated['subject_id'])
            ->whereNull('deleted_at')
            ->first();

        abort_if($subject === null, 404);
        abort_unless($subject->is_active && $subject->status === 'published', 404);

        $assessment = $assessments->resolve($subject, $validated['assessment_id'] ?? null);
        $assessments->ensureAvailable($assessment);

        $result = $attempts->start($request->user(), $subject, $assessment, 'mobile');

        return response()->json([
            'data' => AttemptPresenter::attempt($result['attempt']),
        ], $result['resumed'] ? 200 : 201);
    }

    /**
     * Ответ / пропуск вопроса в серверной попытке (docs/exam-flow.md §5.1).
     */
    public function answer(
        Request $request,
        string $externalId,
        int $position,
        AttemptService $attempts
    ): JsonResponse {
        $validated = $request->validate([
            'answer' => ['nullable', 'string', 'max:100000'],
            'skip' => ['nullable', 'boolean'],
        ]);

        if (! array_key_exists('answer', $validated) && ! ($validated['skip'] ?? false)) {
            throw ValidationException::withMessages([
                'answer' => ['Передайте текст ответа или skip=true.'],
            ]);
        }

        $attempt = $this->findAttempt($request, $externalId, false);
        $question = $attempt->questions()
            ->where('position', $position)
            ->firstOrFail();

        $question = $attempts->answer(
            $question,
            $validated['answer'] ?? null,
            (bool) ($validated['skip'] ?? false)
        );

        $attempt = $attempt->refresh()->load(['subject', 'questions.question']);

        return response()->json([
            'data' => AttemptPresenter::answer($attempt, $question),
        ]);
    }

    public function complete(
        Request $request,
        string $externalId,
        AttemptService $attempts
    ): JsonResponse {
        $attempt = $this->findAttempt($request, $externalId, false);

        $attempt = $attempts->complete($attempt);

        return response()->json(['data' => AttemptPresenter::attempt($attempt)]);
    }

    /**
     * Лог диалога попытки.
     */
    public function messages(Request $request, string $externalId): JsonResponse
    {
        $attempt = $this->findAttempt($request, $externalId);
        $attempt->loadMissing('messages');

        return response()->json([
            'data' => $attempt->messages
                ->map(fn ($message): array => MobilePresenter::message($message))
                ->all(),
        ]);
    }

    /**
     * Офлайн-снимок попытки: сервер сам проверяет каждый ответ
     * (docs/exam-flow.md §5.2). Клиентские earned_points/percent/grade_code
     * не используются.
     */
    public function store(
        Request $request,
        AuditLogger $audit,
        AttemptScoringService $scoring,
        AssessmentService $assessments
    ): JsonResponse {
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
                'completed',
                'expired',
                'abandoned',
            ])],
            'started_at' => ['required', 'date'],
            'expires_at' => ['nullable', 'date'],
            'submitted_at' => ['nullable', 'date'],
            'finished_at' => ['nullable', 'date'],
            'duration_seconds' => ['nullable', 'integer', 'min:0'],
            'source' => ['nullable', Rule::in(['android', 'ios', 'web'])],
            'settings' => ['nullable', 'array'],
            'result' => ['nullable', 'array'],
            'questions' => ['nullable', 'array', 'max:500'],
            'questions.*.position' => ['nullable', 'integer', 'min:1'],
            'questions.*.text' => ['nullable', 'string', 'max:20000'],
            'questions.*.max_score' => ['nullable', 'numeric', 'min:0', 'max:1000'],
            'questions.*.points' => ['nullable', 'array', 'max:100'],
            'questions.*.answer' => ['nullable', 'string', 'max:100000'],
            'messages' => ['nullable', 'array', 'max:5000'],
            'messages.*.id' => ['nullable', 'uuid'],
            'messages.*.sequence' => ['nullable', 'integer', 'min:0'],
            'messages.*.role' => ['required', Rule::in(['user', 'assistant', 'system'])],
            'messages.*.message_type' => ['nullable', Rule::in(['question', 'answer', 'feedback', 'system', 'chat'])],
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

        if ($attempt !== null && $attempt->subject_id !== $subject->id) {
            throw ValidationException::withMessages([
                'subject_id' => ['Попытка уже привязана к другому предмету.'],
            ]);
        }

        $assessment = $attempt?->assessment_id !== null && ! array_key_exists('assessment_id', $validated)
            ? Assessment::find($attempt->assessment_id)
            : null;

        if ($assessment === null) {
            try {
                $assessment = $assessments->resolve($subject, $validated['assessment_id'] ?? null);
            } catch (ValidationException) {
                /*
                 * Старые сборки Android держат в локальной базе свой идентификатор
                 * теста (он появился до серверных assessments). Такой id серверу
                 * неизвестен, и раньше это давало 422: попытка навсегда оставалась
                 * «Ожидает проверки». Принимаем её в тест по умолчанию — баллы и
                 * ключевые пункты всё равно считает сервер.
                 */
                $assessment = $subject->ensureDefaultAssessment();
            }
        }

        if (
            $attempt !== null
            && $attempt->assessment_id !== null
            && (int) $attempt->assessment_id !== (int) $assessment->id
        ) {
            throw ValidationException::withMessages([
                'assessment_id' => ['Попытка уже привязана к другому тесту.'],
            ]);
        }

        $isNew = $attempt === null;
        $attempt ??= new AssessmentAttempt;

        if ($isNew) {
            $assessments->ensureAvailable($assessment);
        }

        $questions = $this->fillPointsFromBank(
            $this->clientQuestions($validated),
            $subject,
            $assessment
        );

        DB::transaction(function () use (
            $attempt,
            $validated,
            $subject,
            $assessment,
            $user,
            $questions
        ): void {
            $finishedAt = isset($validated['finished_at'])
                ? Carbon::parse($validated['finished_at'])
                : (isset($validated['submitted_at'])
                    ? Carbon::parse($validated['submitted_at'])
                    : null);

            $status = $validated['status'] === 'in_progress' ? 'in_progress' : 'graded';

            $attempt->forceFill([
                'external_id' => $validated['id'],
                'user_id' => $user->id,
                'subject_id' => $subject->id,
                'assessment_id' => $assessment->id,
                'status' => $status,
                'attempt_number' => $validated['attempt_number'] ?? 1,
                'started_at' => Carbon::parse($validated['started_at']),
                'expires_at' => isset($validated['expires_at'])
                    ? Carbon::parse($validated['expires_at'])
                    : null,
                'submitted_at' => isset($validated['submitted_at'])
                    ? Carbon::parse($validated['submitted_at'])
                    : null,
                'finished_at' => $finishedAt,
                'completed_at' => $status === 'graded'
                    ? ($finishedAt ?? now())
                    : null,
                'duration_seconds' => $validated['duration_seconds'] ?? null,
                'settings' => $validated['settings'] ?? null,
                'result' => $validated['result'] ?? null,
                'source' => $validated['source'] ?? 'android',
                'questions_count' => count($questions),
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

            $attempt->questions()->delete();

            foreach (array_values($questions) as $index => $question) {
                $attempt->questions()->create([
                    'position' => $index + 1,
                    'text' => $question['text'],
                    'points' => $question['points'] === [] ? null : $question['points'],
                    'max_score' => $question['max_score'],
                    'status' => AttemptQuestion::STATUS_NOT_ANSWERED,
                    'answer' => null,
                    'source' => AttemptQuestion::SOURCE_CLIENT,
                ]);
            }
        });

        // Проверка ответов — вне транзакции: ИИ-сервис может отвечать долго,
        // и держать на это блокировку БД нельзя.
        $stored = $attempt->questions()->orderBy('position')->get();

        foreach ($stored as $index => $question) {
            $clientQuestion = $questions[$index] ?? null;

            if ($clientQuestion === null) {
                continue;
            }

            $answer = trim((string) ($clientQuestion['answer'] ?? ''));

            if ($answer === '') {
                if ($clientQuestion['status'] === AttemptQuestion::STATUS_SKIPPED) {
                    $scoring->markSkipped($question);
                }

                continue;
            }

            $scoring->grade($question, $answer);
        }

        $attempt = $scoring->recalculate(
            $attempt->refresh(),
            $attempt->status !== 'in_progress'
        );

        /*
         * Заменяем «Ожидает проверки» в журнале диалога на настоящий
         * комментарий модели: запись создаётся до проверки, когда балла ещё нет.
         */
        $graded = $attempt->questions()->orderBy('position')->get();
        $feedbackMessages = $attempt->messages()
            ->where('message_type', 'feedback')
            ->orderBy('sequence')
            ->get();

        foreach ($feedbackMessages as $index => $message) {
            $question = $graded[$index] ?? null;

            if ($question !== null && is_string($question->feedback) && $question->feedback !== '') {
                $message->forceFill(['content' => $question->feedback])->save();
            }
        }

        $audit->log(
            $user,
            $isNew ? 'mobile.attempt.uploaded' : 'mobile.attempt.updated',
            'attempt',
            $validated['id'],
            null,
            [
                'subject' => $subject->external_id,
                'percent' => $attempt->percent,
                'grade' => $attempt->grade_code,
            ],
            $request
        );

        $attempt = $attempt->refresh()->load(['subject', 'user', 'assessment', 'questions.question', 'messages']);

        return response()->json([
            'data' => AttemptPresenter::attempt($attempt),
        ], $isNew ? 201 : 200);
    }

    /**
     * Удаление: админ — любую, автор — только незавершённую.
     * Преподаватель чужие результаты не удаляет (docs/exam-flow.md §6).
     */
    public function destroy(Request $request, string $externalId): JsonResponse
    {
        /** @var User $user */
        $user = $request->user();

        $attempt = AssessmentAttempt::where('external_id', $externalId)->firstOrFail();

        if ((int) $attempt->user_id !== (int) $user->id) {
            abort_unless($user->isAdmin(), 403);
        } else {
            abort_if(
                $attempt->status === 'graded',
                422,
                'Завершённую попытку удалить нельзя.'
            );
        }

        $attempt->delete();

        return response()->json(['message' => 'Попытка удалена.']);
    }

    private function findAttempt(
        Request $request,
        string $externalId,
        bool $managerCanView = true
    ): AssessmentAttempt {
        /** @var User $user */
        $user = $request->user();

        $query = AssessmentAttempt::query();

        if (ctype_digit($externalId)) {
            $query->where('id', (int) $externalId);
        } else {
            $query->where('external_id', $externalId);
        }

        return $query
            ->when(
                ! ($managerCanView && $user->isManager()),
                fn ($query) => $query->where('user_id', $user->id)
            )
            ->firstOrFail();
    }

    private function resolveUserId(string $value): int
    {
        $user = User::query()
            ->where('external_id', $value)
            ->when(ctype_digit($value), fn ($query) => $query->orWhere('id', (int) $value))
            ->first();

        return (int) ($user?->id ?? 0);
    }

    /**
     * Восстановить вопросы попытки из снимка клиента.
     *
     * Новые клиенты присылают `questions`; старые — `result.questions`
     * и/или пары сообщений «вопрос ассистента → ответ пользователя».
     * Сервер принимает только формулировку, пункты и ответы, но не баллы.
     *
     * @param  array<string, mixed>  $validated
     * @return list<array{text:string, points:list<array{position:int,text:string,quote:?string,weight:float}>,
     *                    max_score:float, answer:?string, status:string}>
     */
    private function clientQuestions(array $validated): array
    {
        $questions = [];
        $current = null;

        foreach (array_values($validated['messages'] ?? []) as $message) {
            $role = (string) ($message['role'] ?? '');
            $type = $message['message_type'] ?? null;
            $metadata = is_array($message['metadata'] ?? null) ? $message['metadata'] : [];

            if ($role === 'assistant' && $type === 'question') {
                $questions[] = [
                    'text' => trim((string) ($message['content'] ?? '')),
                    'points' => $this->normalizePoints(
                        $metadata['question']['points'] ?? ($metadata['points'] ?? [])
                    ),
                    'max_score' => 1.0,
                    'answer' => null,
                    'status' => AttemptQuestion::STATUS_NOT_ANSWERED,
                ];
                $current = array_key_last($questions);

                continue;
            }

            if ($role === 'user' && ($type === 'answer' || $type === null)) {
                $content = (string) ($message['content'] ?? '');

                if ($current !== null && $questions[$current]['answer'] === null) {
                    $questions[$current]['answer'] = $content;
                    $questions[$current]['status'] = trim($content) === ''
                        ? AttemptQuestion::STATUS_SKIPPED
                        : AttemptQuestion::STATUS_ANSWERED;
                }
            }
        }

        $rows = $validated['questions'] ?? ($validated['result']['questions'] ?? null);

        if (is_array($rows)) {
            foreach (array_values($rows) as $index => $row) {
                if (! is_array($row)) {
                    continue;
                }

                $text = trim((string) ($row['text'] ?? $row['question'] ?? ''));
                $maxScore = (float) ($row['maxScore'] ?? $row['max_score'] ?? 1);
                $points = $this->normalizePoints($row['points'] ?? []);
                $hasAnswer = array_key_exists('answer', $row);
                $answer = $hasAnswer ? (string) ($row['answer'] ?? '') : null;
                $status = $hasAnswer
                    ? (trim((string) $answer) === ''
                        ? AttemptQuestion::STATUS_SKIPPED
                        : AttemptQuestion::STATUS_ANSWERED)
                    : AttemptQuestion::STATUS_NOT_ANSWERED;

                if (isset($questions[$index])) {
                    if ($questions[$index]['text'] === '') {
                        $questions[$index]['text'] = $text;
                    }

                    if ($questions[$index]['points'] === []) {
                        $questions[$index]['points'] = $points;
                    }

                    $questions[$index]['max_score'] = max(0.01, $maxScore ?: 1);

                    if ($questions[$index]['answer'] === null && $hasAnswer) {
                        $questions[$index]['answer'] = $answer;
                        $questions[$index]['status'] = $status;
                    }

                    continue;
                }

                $questions[] = [
                    'text' => $text,
                    'points' => $points,
                    'max_score' => max(0.01, $maxScore ?: 1),
                    'answer' => $answer,
                    'status' => $status,
                ];
            }
        }

        foreach ($questions as $index => $question) {
            if ($question['text'] === '') {
                $questions[$index]['text'] = 'Вопрос '.($index + 1);
            }

            if (trim((string) ($question['answer'] ?? '')) === '') {
                $questions[$index]['answer'] = null;

                if ($question['status'] === AttemptQuestion::STATUS_ANSWERED) {
                    $questions[$index]['status'] = AttemptQuestion::STATUS_NOT_ANSWERED;
                }
            }
        }

        return $questions;
    }

    /**
     * Клиент присылает снимок вопросов, но в старых сборках у вопросов нет
     * ключевых пунктов. Тогда ИИ нечего проверять: попытка получает
     * needs_review, а в разборе нет пунктов. Подставляем пункты из банка
     * по тексту вопроса — сервер остаётся авторитетным источником.
     *
     * @param  list<array<string, mixed>>  $questions
     * @return list<array<string, mixed>>
     */
    private function fillPointsFromBank(array $questions, Subject $subject, Assessment $assessment): array
    {
        $texts = [];

        foreach ($questions as $question) {
            $text = trim((string) ($question['text'] ?? ''));

            if ($text !== '') {
                $texts[] = $text;
            }
        }

        if ($texts === []) {
            return $questions;
        }

        $bank = Question::query()
            ->with('points')
            ->where('subject_id', $subject->id)
            ->where(function ($query) use ($assessment): void {
                $query->where('assessment_id', $assessment->id);

                if ($assessment->is_default) {
                    $query->orWhereNull('assessment_id');
                }
            })
            ->whereIn('text', array_values(array_unique($texts)))
            ->get()
            ->keyBy(fn (Question $question): string => trim((string) $question->text));

        foreach ($questions as $index => $question) {
            $match = $bank->get(trim((string) ($question['text'] ?? '')));

            if ($match === null) {
                continue;
            }

            if (($question['points'] ?? []) === []) {
                $points = $match->points
                    ->map(fn ($point): array => [
                        'text' => (string) $point->text,
                        'quote' => $point->quote,
                        'weight' => (float) $point->weight,
                    ])
                    ->all();

                $questions[$index]['points'] = $this->normalizePoints($points);
            }

            if ((float) ($question['max_score'] ?? 0.01) <= 0.01) {
                $questions[$index]['max_score'] = max(0.01, (float) ($match->max_score ?? 1));
            }
        }

        return $questions;
    }

    /**
     * @return list<array{position:int,text:string,quote:?string,weight:float}>
     */
    private function normalizePoints(mixed $points): array
    {
        if (! is_array($points)) {
            return [];
        }

        $normalized = [];

        foreach (array_values($points) as $index => $point) {
            if (! is_array($point)) {
                continue;
            }

            $text = trim((string) ($point['text'] ?? ''));

            if ($text === '') {
                continue;
            }

            $normalized[] = [
                'position' => $index + 1,
                'text' => $text,
                'quote' => isset($point['quote']) && $point['quote'] !== ''
                    ? (string) $point['quote']
                    : null,
                'weight' => isset($point['weight']) && is_numeric($point['weight'])
                    ? (float) $point['weight']
                    : 1.0,
            ];
        }

        return $normalized;
    }
}

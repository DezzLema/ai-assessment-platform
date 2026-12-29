<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Concerns\EnsuresRoles;
use App\Http\Controllers\Controller;
use App\Jobs\GenerateQuestionsJob;
use App\Models\Assessment;
use App\Models\GenerationJob;
use App\Models\Question;
use App\Models\Subject;
use App\Services\AssessmentService;
use App\Services\QuestionGenerationService;
use App\Support\AuditLogger;
use App\Support\MobilePresenter;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Arr;
use Illuminate\Support\Carbon;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Str;
use Illuminate\Validation\Rule;
use Illuminate\Validation\ValidationException;

/**
 * Предметы и банк вопросов в мобильной админке.
 */
class MobileSubjectController extends Controller
{
    use EnsuresRoles;

    // Предметы: студенту только опубликованные, менеджеру все.
    public function index(Request $request): JsonResponse
    {
        $isManager = (bool) $request->user()?->isManager();

        $subjects = Subject::query()
            ->whereNull('deleted_at')
            ->when(! $isManager, function ($query): void {
                $query->where('is_active', true)->where('status', 'published');
            })
            ->orderBy('name')
            ->get();

        return response()->json([
            'data' => $subjects
                ->map(fn (Subject $subject): array => MobilePresenter::subject($subject))
                ->all(),
        ]);
    }

    // Создаёт или обновляет предмет по id с клиента.
    public function store(Request $request, AuditLogger $audit, AssessmentService $assessments): JsonResponse
    {
        $this->ensureAdmin($request);

        $validated = $this->validatePayload($request, true);

        $subject = null;

        if (! empty($validated['id'])) {
            $subject = Subject::where('external_id', $validated['id'])->first();
        }

        $subject ??= new Subject;
        $subject->external_id = $validated['id'] ?? $subject->external_id;

        $before = $subject->exists ? [
            'title' => $subject->name,
            'isActive' => $subject->is_active,
        ] : null;

        $this->fillSubject($subject, $validated);
        $subject->save();
        $assessments->syncDefaultFromSubject($subject, $this->assessmentChanges($validated));
        $this->applyAssessmentId($subject, $validated, $assessments);

        $audit->log(
            $request->user(),
            $before === null ? 'mobile.subject.created' : 'mobile.subject.updated',
            'subject',
            $subject->external_id,
            $before,
            ['title' => $subject->name, 'isActive' => $subject->is_active],
            $request
        );

        return response()->json(['data' => MobilePresenter::subject($subject->refresh())], 201);
    }

    // Обновляет предмет.
    public function update(
        Request $request,
        string $externalId,
        AuditLogger $audit,
        AssessmentService $assessments
    ): JsonResponse {
        $this->ensureManager($request);

        $subject = Subject::where('external_id', $externalId)->firstOrFail();
        $validated = $this->validatePayload($request, false);

        $before = [
            'title' => $subject->name,
            'isActive' => $subject->is_active,
            'status' => $subject->status,
        ];

        $this->fillSubject($subject, $validated);
        $subject->save();
        $assessments->syncDefaultFromSubject($subject, $this->assessmentChanges($validated));
        $this->applyAssessmentId($subject, $validated, $assessments);

        $audit->log(
            $request->user(),
            'mobile.subject.updated',
            'subject',
            $subject->external_id,
            $before,
            ['title' => $subject->name, 'isActive' => $subject->is_active],
            $request
        );

        return response()->json(['data' => MobilePresenter::subject($subject->refresh())]);
    }

    // Удаляет предмет или отправляет в архив, если есть попытки.
    public function destroy(Request $request, string $externalId, AuditLogger $audit): JsonResponse
    {
        $this->ensureAdmin($request);

        $subject = Subject::where('external_id', $externalId)->firstOrFail();

        $before = ['title' => $subject->name];

        if ($subject->attempts()->exists()) {
            // Историю попыток нельзя терять: предмет уходит в архив.
            $subject->forceFill([
                'is_active' => false,
                'status' => 'archived',
                'deleted_at' => now(),
            ])->save();
        } else {
            $subject->delete();
        }

        $audit->log(
            $request->user(),
            'mobile.subject.deleted',
            'subject',
            $externalId,
            $before,
            null,
            $request
        );

        return response()->json(['message' => 'Предмет удалён.']);
    }

    // Вопросы банка для админки.
    public function questions(
        Request $request,
        string $externalId,
        AssessmentService $assessments
    ): JsonResponse {
        $this->ensureManager($request);

        $subject = Subject::where('external_id', $externalId)->firstOrFail();
        $assessment = $assessments->resolve($subject, $request->query('assessment_id'));

        $questions = $subject->questions()
            ->whereNull('deleted_at')
            ->where('assessment_id', $assessment->id)
            ->with('points')
            ->orderBy('id')
            ->get();

        return response()->json([
            'data' => $questions
                ->map(fn (Question $question): array => MobilePresenter::question($question))
                ->all(),
        ]);
    }

    /**
     * Вопросы предмета для студента: те же данные, что в bootstrap,
     * но по одному предмету.
     */
    public function subjectQuestions(
        Request $request,
        string $externalId,
        AssessmentService $assessments
    ): JsonResponse {
        $subject = Subject::where('external_id', $externalId)
            ->whereNull('deleted_at')
            ->firstOrFail();

        $assessment = $assessments->resolve($subject, $request->query('assessment_id'));

        if (! $request->user()?->isManager()) {
            abort_unless(
                $subject->is_active && $subject->status === 'published' && $assessment->isPublished(),
                404
            );
        }

        $questions = $subject->questions()
            ->whereNull('deleted_at')
            ->where('assessment_id', $assessment->id)
            ->where('status', 'active')
            ->with('points')
            ->orderBy('id')
            ->get();

        return response()->json([
            'data' => $questions
                ->map(fn (Question $question): array => MobilePresenter::question($question))
                ->all(),
        ]);
    }

    // Создаёт вопрос в банке.
    public function storeQuestion(
        Request $request,
        string $externalId,
        AuditLogger $audit,
        AssessmentService $assessments
    ): JsonResponse {
        $this->ensureManager($request);

        $subject = Subject::where('external_id', $externalId)->firstOrFail();
        $validated = $this->validateQuestion($request, true);

        $assessment = $this->questionAssessment($subject, $validated, $assessments);
        $question = $this->upsertQuestion($subject, $assessment, $validated);

        $audit->log(
            $request->user(),
            'mobile.question.saved',
            'question',
            $question->external_id,
            null,
            ['subject' => $subject->external_id, 'text' => mb_substr($question->text, 0, 120)],
            $request
        );

        return response()->json(['data' => MobilePresenter::question($question->refresh())], 201);
    }

    // Обновляет вопрос и переписывает его пункты.
    public function updateQuestion(
        Request $request,
        string $externalId,
        string $questionExternalId,
        AuditLogger $audit,
        AssessmentService $assessments
    ): JsonResponse {
        $this->ensureManager($request);

        $subject = Subject::where('external_id', $externalId)->firstOrFail();
        $question = Question::where('external_id', $questionExternalId)
            ->where('subject_id', $subject->id)
            ->firstOrFail();

        $validated = $this->validateQuestion($request, false);

        $assessment = $this->questionAssessment($subject, $validated, $assessments);

        if ($assessment !== null && $question->assessment_id !== null && $question->assessment_id !== $assessment->id) {
            throw ValidationException::withMessages([
                'assessment_id' => ['Вопрос принадлежит другому тесту.'],
            ]);
        }

        if ($assessment !== null) {
            $question->assessment_id = $assessment->id;
        } elseif ($question->assessment_id === null) {
            $question->assessment_id = $subject->ensureDefaultAssessment()->id;
        }

        if (array_key_exists('text', $validated)) {
            $question->text = $validated['text'];
        }
        if (array_key_exists('max_score', $validated)) {
            $question->max_score = $validated['max_score'];
        }
        if (array_key_exists('explanation', $validated)) {
            $question->explanation = $validated['explanation'];
        }
        if (array_key_exists('status', $validated)) {
            $question->status = $validated['status'];
        }
        if (array_key_exists('is_generated', $validated)) {
            $question->is_generated = $validated['is_generated'];
        }

        $question->version = $question->version + 1;
        $question->save();

        if (array_key_exists('points', $validated)) {
            $this->replacePoints($question, $validated['points']);
        }

        $audit->log(
            $request->user(),
            'mobile.question.updated',
            'question',
            $question->external_id,
            null,
            ['text' => mb_substr($question->text, 0, 120), 'version' => $question->version],
            $request
        );

        return response()->json(['data' => MobilePresenter::question($question->refresh())]);
    }

    // Отправляет вопрос в архив.
    public function destroyQuestion(
        Request $request,
        string $externalId,
        string $questionExternalId,
        AuditLogger $audit
    ): JsonResponse {
        $this->ensureManager($request);

        $subject = Subject::where('external_id', $externalId)->firstOrFail();
        $question = Question::where('external_id', $questionExternalId)
            ->where('subject_id', $subject->id)
            ->firstOrFail();

        $question->forceFill([
            'status' => 'archived',
            'deleted_at' => now(),
        ])->save();

        $audit->log(
            $request->user(),
            'mobile.question.deleted',
            'question',
            $questionExternalId,
            ['text' => mb_substr($question->text, 0, 120)],
            null,
            $request
        );

        return response()->json(['message' => 'Вопрос переведён в архив.']);
    }

    // Сохраняет пачку вопросов в одной транзакции.
    public function batchQuestions(
        Request $request,
        string $externalId,
        AuditLogger $audit,
        AssessmentService $assessments
    ): JsonResponse {
        $this->ensureManager($request);

        $subject = Subject::where('external_id', $externalId)->firstOrFail();

        $validated = $request->validate([
            'questions' => ['required', 'array', 'max:200'],
            'questions.*' => ['array'],
            'questions.*.assessment_id' => ['sometimes', 'nullable', 'uuid'],
        ]);

        $saved = DB::transaction(function () use ($subject, $validated, $request, $audit, $assessments) {
            return collect($validated['questions'])->map(function (array $item) use ($subject, $request, $audit, $assessments) {
                $assessment = $this->questionAssessment($subject, $item, $assessments);
                $question = $this->upsertQuestion($subject, $assessment, $item);

                $audit->log(
                    $request->user(),
                    'mobile.question.saved',
                    'question',
                    $question->external_id,
                    null,
                    ['subject' => $subject->external_id],
                    $request
                );

                return MobilePresenter::question($question->refresh());
            })->all();
        });

        return response()->json(['data' => $saved], 201);
    }

    /**
     * Запускает фоновую генерацию вопросов и отдаёт id задачи:
     * клиент опрашивает статус и рисует прогресс.
     */
    public function generateQuestions(
        Request $request,
        string $externalId,
        AuditLogger $audit,
        AssessmentService $assessments
    ): JsonResponse {
        $this->ensureManager($request);

        $subject = Subject::where('external_id', $externalId)
            ->whereNull('deleted_at')
            ->firstOrFail();

        $validated = $request->validate([
            'count' => ['nullable', 'integer', 'min:1', 'max:50'],
            'assessment_id' => ['nullable', 'uuid'],
        ]);

        $count = (int) ($validated['count'] ?? 5);
        $assessment = $assessments->resolve($subject, $validated['assessment_id'] ?? null);

        $job = GenerationJob::create([
            'subject_id' => $subject->id,
            'assessment_id' => $assessment->id,
            'user_id' => $request->user()?->id,
            'requested' => $count,
            'created_count' => 0,
            'status' => GenerationJob::STATUS_QUEUED,
        ]);

        GenerateQuestionsJob::dispatch($job->external_id)->onQueue('ai');

        $audit->log(
            $request->user(),
            'mobile.question.generation_started',
            'subject',
            $subject->external_id,
            null,
            ['requested' => $count, 'job' => $job->external_id],
            $request
        );

        return response()->json([
            'data' => $this->presentGenerationJob($job),
        ], 202);
    }

    /**
     * Статус фоновой генерации и сколько вопросов уже создано.
     */
    public function generationStatus(Request $request, string $jobExternalId): JsonResponse
    {
        $this->ensureManager($request);

        $job = GenerationJob::where('external_id', $jobExternalId)->firstOrFail();

        return response()->json([
            'data' => $this->presentGenerationJob($job),
        ]);
    }

    // Последние 10 задач генерации по предмету.
    public function generationHistory(Request $request, string $externalId): JsonResponse
    {
        $this->ensureManager($request);

        $subject = Subject::where('external_id', $externalId)->firstOrFail();

        $jobs = GenerationJob::query()
            ->where('subject_id', $subject->id)
            ->orderByDesc('id')
            ->limit(10)
            ->get();

        return response()->json([
            'data' => $jobs
                ->map(fn (GenerationJob $job): array => [
                    'jobId' => $job->external_id,
                    'status' => $job->status,
                    'requested' => $job->requested,
                    'created' => $job->created_count,
                    'skipped' => $job->skipped_count,
                    'error' => $job->error,
                    'createdAt' => $job->created_at?->toIso8601ZuluString(),
                ])
                ->all(),
        ]);
    }

    // Отменяет генерацию, уже созданные вопросы остаются.
    public function cancelGeneration(Request $request, string $jobExternalId): JsonResponse
    {
        $this->ensureManager($request);

        $job = GenerationJob::where('external_id', $jobExternalId)->firstOrFail();

        if (! $job->isFinished()) {
            $job->forceFill([
                'status' => GenerationJob::STATUS_CANCELLED,
                'error' => 'Генерация отменена. Уже созданные вопросы сохранены.',
            ])->save();
        }

        return response()->json([
            'data' => $this->presentGenerationJob($job->refresh()),
        ]);
    }

    // Задача генерации в формате API.
    private function presentGenerationJob(GenerationJob $job): array
    {
        return [
            'jobId' => $job->external_id,
            'status' => $job->status,
            'requested' => $job->requested,
            'created' => $job->created_count,
            'skipped' => $job->skipped_count,
            'error' => $job->error,
        ];
    }

    /**
     * Переносит старый id теста из формы предмета на тест по умолчанию.
     *
     * @param  array<string, mixed>  $validated
     */
    private function applyAssessmentId(
        Subject $subject,
        array $validated,
        AssessmentService $assessments
    ): void {
        $externalId = $validated['assessment_id'] ?? null;

        if (is_string($externalId) && $externalId !== '') {
            $assessments->adoptExternalId($subject, $externalId);
        }
    }

    /**
     * Тест, к которому клиент относит вопрос, или null если не указан.
     */
    private function questionAssessment(
        Subject $subject,
        array $payload,
        AssessmentService $assessments
    ): ?Assessment {
        $externalId = $payload['assessment_id'] ?? null;

        if ($externalId === null || $externalId === '') {
            return null;
        }

        return $assessments->resolve($subject, (string) $externalId);
    }

    /**
     * Поля формы предмета, которые дублируются в тесте по умолчанию.
     *
     * @return array<string, mixed>
     */
    private function assessmentChanges(array $validated): array
    {
        $changes = Arr::except($validated, ['id', 'assessment_id', 'title', 'is_active']);

        if (array_key_exists('title', $validated)) {
            $changes['name'] = $validated['title'];
        }

        return $changes;
    }

    // Создаёт или обновляет вопрос вместе с пунктами.
    private function upsertQuestion(Subject $subject, ?Assessment $assessment, array $payload): Question
    {
        $question = isset($payload['id'])
            ? Question::where('external_id', $payload['id'])->first()
            : null;

        if ($question !== null && $question->subject_id !== $subject->id) {
            throw ValidationException::withMessages([
                'id' => ['Вопрос принадлежит другому предмету.'],
            ]);
        }

        if (
            $question !== null
            && $assessment !== null
            && $question->assessment_id !== null
            && $question->assessment_id !== $assessment->id
        ) {
            throw ValidationException::withMessages([
                'assessment_id' => ['Вопрос принадлежит другому тесту.'],
            ]);
        }

        $isNew = $question === null;
        $question ??= new Question;

        $question->subject_id = $subject->id;
        $question->assessment_id = $assessment?->id
            ?? $question->assessment_id
            ?? $subject->ensureDefaultAssessment()->id;
        $question->external_id = $payload['id'] ?? $question->external_id ?? (string) Str::uuid();
        $question->text = $payload['text'];
        $question->type = $payload['type'] ?? 'open';
        $question->max_score = $payload['max_score'] ?? 1;
        $question->explanation = $payload['explanation'] ?? null;
        $question->is_generated = $payload['is_generated'] ?? false;
        $question->generation_model_code = $payload['generation_model_code'] ?? null;
        $question->prompt_code = $payload['prompt_code'] ?? null;
        $question->status = $payload['status'] ?? 'active';
        $question->version = $isNew ? 1 : $question->version + 1;
        $question->created_by = $payload['created_by'] ?? $question->created_by;
        $question->save();

        $this->replacePoints($question, $payload['points'] ?? []);

        return $question;
    }

    // Заменяет пункты вопроса целиком.
    private function replacePoints(Question $question, array $points): void
    {
        $question->points()->delete();

        foreach (array_values($points) as $index => $point) {
            $question->points()->create([
                'position' => $point['position'] ?? $index + 1,
                'text' => $point['text'],
                'quote' => $point['quote'] ?? null,
                'weight' => $point['weight'] ?? 1,
            ]);
        }
    }

    // Правила полей предмета.
    private function validatePayload(Request $request, bool $creating): array
    {
        $required = $creating ? 'required' : 'sometimes';

        $validated = $request->validate([
            'id' => ['nullable', 'uuid'],
            'assessment_id' => ['nullable', 'uuid'],
            'code' => ['nullable', 'string', 'max:50'],
            'title' => [$required, 'string', 'max:200'],
            'description' => ['sometimes', 'nullable', 'string', 'max:10000'],
            'is_active' => ['sometimes', 'boolean'],
            'status' => ['sometimes', Rule::in(['draft', 'published', 'archived'])],
            'max_attempts' => ['sometimes', 'nullable', 'integer', 'min:1'],
            'available_from' => ['sometimes', 'nullable', 'date'],
            'available_until' => ['sometimes', 'nullable', 'date'],
            'duration_minutes' => ['sometimes', 'integer', 'min:1', 'max:1440'],
            'questions_count' => ['sometimes', 'integer', 'min:1', 'max:500'],
            'timezone' => ['sometimes', 'string', 'max:64'],
            'passing_score' => ['sometimes', 'numeric', 'min:0', 'max:100'],
            'shuffle_questions' => ['sometimes', 'boolean'],
            'show_results_immediately' => ['sometimes', 'boolean'],
        ]);

        if (! $creating && $validated === []) {
            throw ValidationException::withMessages([
                'subject' => ['Укажите хотя бы одно поле для изменения.'],
            ]);
        }

        if (
            isset($validated['available_from'], $validated['available_until'])
            && $validated['available_from'] !== null
            && $validated['available_until'] !== null
            && Carbon::parse($validated['available_until'])->lessThanOrEqualTo(
                Carbon::parse($validated['available_from'])
            )
        ) {
            throw ValidationException::withMessages([
                'available_until' => ['Дедлайн должен быть позже начала доступа.'],
            ]);
        }

        return $validated;
    }

    // Переносит поля запроса в модель предмета.
    private function fillSubject(Subject $subject, array $validated): void
    {
        if (array_key_exists('title', $validated)) {
            $subject->name = $validated['title'];
        }
        if (array_key_exists('description', $validated)) {
            $subject->description = $validated['description'];
        }
        if (array_key_exists('code', $validated)) {
            $subject->code = $validated['code'];
        }
        if (array_key_exists('is_active', $validated)) {
            $subject->is_active = $validated['is_active'];
        }
        if (array_key_exists('status', $validated)) {
            $subject->status = $validated['status'];
        } else {
            $subject->status ??= 'published';
        }
        if (array_key_exists('max_attempts', $validated)) {
            $subject->max_attempts = $validated['max_attempts'];
        }
        if (array_key_exists('available_from', $validated)) {
            $subject->available_from = $validated['available_from']
                ? Carbon::parse($validated['available_from'])
                : null;
        }
        if (array_key_exists('available_until', $validated)) {
            $subject->available_until = $validated['available_until']
                ? Carbon::parse($validated['available_until'])
                : null;
        }
        if (array_key_exists('duration_minutes', $validated)) {
            $subject->duration_minutes = $validated['duration_minutes'];
        }
        if (array_key_exists('questions_count', $validated)) {
            $subject->questions_count = $validated['questions_count'];
        }
        if (array_key_exists('timezone', $validated)) {
            $subject->timezone = $validated['timezone'];
        }
        if (array_key_exists('passing_score', $validated)) {
            $subject->passing_score = $validated['passing_score'];
        }
        if (array_key_exists('shuffle_questions', $validated)) {
            $subject->shuffle_questions = $validated['shuffle_questions'];
        }
        if (array_key_exists('show_results_immediately', $validated)) {
            $subject->show_results_immediately = $validated['show_results_immediately'];
        }

        $subject->assessment_external_id = $validated['assessment_id']
            ?? $subject->assessment_external_id
            ?? (string) Str::uuid();

        if ($subject->published_at === null && ($subject->status ?? 'published') === 'published') {
            $subject->published_at = now();
        }
    }

    // Правила полей вопроса.
    private function validateQuestion(Request $request, bool $creating): array
    {
        $required = $creating ? 'required' : 'sometimes';

        return $request->validate([
            'id' => ['nullable', 'uuid'],
            'assessment_id' => ['sometimes', 'nullable', 'uuid'],
            'text' => [$required, 'string', 'max:20000'],
            'type' => ['sometimes', Rule::in(['open', 'single_choice', 'multiple_choice'])],
            'max_score' => ['sometimes', 'numeric', 'min:0.01', 'max:1000'],
            'explanation' => ['sometimes', 'nullable', 'string', 'max:20000'],
            'is_generated' => ['sometimes', 'boolean'],
            'generation_model_code' => ['sometimes', 'nullable', 'string', 'max:100'],
            'prompt_code' => ['sometimes', 'nullable', 'string', 'max:100'],
            'status' => ['sometimes', Rule::in(['active', 'archived'])],
            'points' => ['sometimes', 'array', 'max:100'],
            'points.*.text' => ['required_with:points', 'string', 'max:20000'],
            'points.*.quote' => ['nullable', 'string', 'max:20000'],
            'points.*.weight' => ['nullable', 'numeric', 'min:0', 'max:100'],
            'points.*.position' => ['nullable', 'integer', 'min:1'],
        ]);
    }
}

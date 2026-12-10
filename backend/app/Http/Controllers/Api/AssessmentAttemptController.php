<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Concerns\EnsuresRoles;
use App\Http\Controllers\Controller;
use App\Models\AssessmentAttempt;
use App\Models\Subject;
use App\Models\User;
use App\Services\AttemptService;
use App\Support\AttemptPresenter;
use App\Support\MobilePresenter;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Carbon;
use Illuminate\Validation\ValidationException;
use Symfony\Component\HttpFoundation\StreamedResponse;

/**
 * Веб-API попыток (docs/exam-flow.md §4).
 *
 * Вопросы выбирает и баллы считает сервер; клиент только присылает ответы.
 */
class AssessmentAttemptController extends Controller
{
    use EnsuresRoles;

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

    /**
     * Плоский список попыток для экрана «Все попытки» плюс `meta`
     * для постраничной навигации.
     */
    public function index(Request $request): JsonResponse
    {
        /** @var User $user */
        $user = $request->user();
        $manager = $user->isManager();
        $filters = $this->validatedFilters($request);

        $attempts = $this->filteredQuery($request, $filters, $manager)
            ->with('subject:id,name')
            ->when($manager, fn ($query) => $query->with('user:id,name,email'))
            ->orderByDesc('started_at')
            ->paginate($this->perPage($request))
            ->withQueryString();

        return response()->json([
            'data' => collect($attempts->items())
                ->map(fn (AssessmentAttempt $attempt): array => $this->listItem($attempt))
                ->all(),
            'meta' => [
                'currentPage' => $attempts->currentPage(),
                'perPage' => $attempts->perPage(),
                'total' => $attempts->total(),
                'lastPage' => $attempts->lastPage(),
            ],
        ]);
    }

    /**
     * Выгрузка результатов в CSV (admin/teacher).
     */
    public function export(Request $request): StreamedResponse
    {
        $this->ensureManager($request);

        $filters = $this->validatedFilters($request);

        $attempts = $this->filteredQuery($request, $filters, true)
            ->with(['subject:id,name', 'user:id,name,email'])
            ->orderByDesc('started_at')
            ->get();

        $filename = 'attempts-'.now()->format('Ymd-His').'.csv';

        return response()->streamDownload(function () use ($attempts): void {
            $handle = fopen('php://output', 'w');

            if ($handle === false) {
                return;
            }

            // BOM, чтобы Excel открыл русские заголовки в UTF-8.
            fwrite($handle, "\xEF\xBB\xBF");

            fputcsv($handle, [
                'ID попытки',
                'Студент',
                'Почта',
                'Предмет',
                'Статус',
                'Начало',
                'Завершение',
                'Баллы',
                'Максимум',
                'Процент',
                'Оценка',
                'На проверке',
            ], ';');

            foreach ($attempts as $attempt) {
                fputcsv($handle, [
                    $attempt->external_id,
                    $attempt->user?->name,
                    $attempt->user?->email,
                    $attempt->subject?->name,
                    $attempt->status,
                    $attempt->started_at?->toIso8601ZuluString(),
                    ($attempt->completed_at ?? $attempt->finished_at)?->toIso8601ZuluString(),
                    $attempt->earned_points,
                    $attempt->max_points,
                    $attempt->percent,
                    $attempt->grade_code,
                    $attempt->needs_review ? 'да' : 'нет',
                ], ';');
            }

            fclose($handle);
        }, $filename, [
            'Content-Type' => 'text/csv; charset=UTF-8',
        ]);
    }

    public function store(
        Request $request,
        Subject $subject,
        AttemptService $attempts
    ): JsonResponse {
        abort_unless($subject->is_active && $subject->status === 'published', 404);

        $result = $attempts->start($request->user(), $subject, 'web');

        return response()->json([
            'data' => AttemptPresenter::attempt($result['attempt']),
        ], $result['resumed'] ? 200 : 201);
    }

    public function show(
        Request $request,
        string $attemptId,
        AttemptService $attempts
    ): JsonResponse {
        $attempt = $this->findAttempt($request, $attemptId);
        $attempt = $attempts->expireIfNeeded($attempt);

        return response()->json(['data' => AttemptPresenter::attempt($attempt)]);
    }

    /**
     * Ответ на вопрос или пропуск (docs/exam-flow.md §4.2).
     */
    public function updateQuestion(
        Request $request,
        string $attemptId,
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

        $attempt = $this->findAttempt($request, $attemptId);
        $this->ensureAttemptOwner($request, $attempt);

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
        string $attemptId,
        AttemptService $attempts
    ): JsonResponse {
        $attempt = $this->findAttempt($request, $attemptId);
        $this->ensureAttemptOwner($request, $attempt);

        $attempt = $attempts->complete($attempt);

        return response()->json(['data' => AttemptPresenter::attempt($attempt)]);
    }

    /**
     * Совместимость со старым чатом: сообщение пишется в лог диалога, а если
     * у попытки есть вопросы — уходит в новый поток (ответ на текущий вопрос)
     * и не может обойти серверную проверку.
     */
    public function storeMessage(
        Request $request,
        string $attemptId,
        AttemptService $attempts
    ): JsonResponse {
        $validated = $request->validate([
            'content' => ['required', 'string', 'max:10000'],
        ]);

        $attempt = $this->findAttempt($request, $attemptId);
        $this->ensureAttemptOwner($request, $attempt);
        $attempts->assertAnswerable($attempt);

        $question = $attempt->questions()->exists()
            ? $attempts->currentQuestion($attempt)
            : null;

        if ($question === null) {
            $message = $attempts->logMessage(
                $attempt,
                'user',
                $validated['content'],
                [],
                'chat'
            );

            return response()->json(['data' => MobilePresenter::message($message)], 201);
        }

        $userMessage = $attempts->logMessage(
            $attempt,
            'user',
            $validated['content'],
            ['position' => $question->position],
            'answer',
            $question->external_id
        );

        $question = $attempts->answer($question, $validated['content'], false, false);

        $assistantMessage = $question->feedback === null
            ? null
            : $attempts->logMessage(
                $attempt,
                'assistant',
                (string) $question->feedback,
                [
                    'score' => $question->score,
                    'position' => $question->position,
                    'needs_review' => $question->needsReview(),
                ],
                'feedback',
                $question->external_id
            );

        $attempt = $attempt->refresh()->load(['subject', 'questions.question']);

        return response()->json([
            'data' => MobilePresenter::message($userMessage),
            'assistant_message' => $assistantMessage === null
                ? null
                : MobilePresenter::message($assistantMessage),
            'result' => AttemptPresenter::attempt($attempt, false),
        ], 201);
    }

    /**
     * Фильтры списка и выгрузки.
     *
     * @return array<string, mixed>
     */
    private function validatedFilters(Request $request): array
    {
        return $request->validate([
            'subject_id' => ['nullable', 'string', 'max:64'],
            'status' => ['nullable', 'string', 'max:30'],
            'user_id' => ['nullable', 'string', 'max:64'],
            'from' => ['nullable', 'date'],
            'to' => ['nullable', 'date'],
            'per_page' => ['nullable', 'integer', 'min:1', 'max:500'],
        ]);
    }

    private function filteredQuery(Request $request, array $filters, bool $manager)
    {
        $query = AssessmentAttempt::query();

        if (! $manager) {
            $query->where('user_id', $request->user()->id);
        }

        if (! empty($filters['status'])) {
            $query->where('status', $filters['status']);
        }

        if (! empty($filters['subject_id'])) {
            $query->where('subject_id', $this->resolveSubjectId($filters['subject_id']));
        }

        if ($manager && ! empty($filters['user_id'])) {
            $query->where('user_id', $this->resolveUserId($filters['user_id']));
        }

        if (! empty($filters['from'])) {
            $query->where('started_at', '>=', Carbon::parse($filters['from'])->startOfDay());
        }

        if (! empty($filters['to'])) {
            $query->where('started_at', '<=', Carbon::parse($filters['to'])->endOfDay());
        }

        return $query;
    }

    private function perPage(Request $request): int
    {
        return min(max((int) $request->query('per_page', 100), 1), 500);
    }

    private function resolveSubjectId(string $value): int
    {
        $subject = Subject::query()
            ->where('external_id', $value)
            ->when(ctype_digit($value), fn ($query) => $query->orWhere('id', (int) $value))
            ->first();

        return (int) ($subject?->id ?? 0);
    }

    private function resolveUserId(string $value): int
    {
        $user = User::query()
            ->where('external_id', $value)
            ->when(ctype_digit($value), fn ($query) => $query->orWhere('id', (int) $value))
            ->first();

        return (int) ($user?->id ?? 0);
    }

    private function findAttempt(Request $request, string $attemptRef): AssessmentAttempt
    {
        /** @var User $user */
        $user = $request->user();

        $attempt = AssessmentAttempt::query()
            ->where(function ($query) use ($attemptRef): void {
                $query->where('external_id', $attemptRef);

                if (ctype_digit($attemptRef)) {
                    // Совместимость со старыми ссылками на целочисленный id.
                    $query->orWhere('id', (int) $attemptRef);
                }
            })
            ->when(! $user->isManager(), fn ($query) => $query->where('user_id', $user->id))
            ->firstOrFail();

        return $attempt;
    }

    private function ensureAttemptOwner(Request $request, AssessmentAttempt $attempt): void
    {
        abort_unless(
            (int) $attempt->user_id === (int) $request->user()->id,
            403,
            'Отвечать можно только на свою попытку.'
        );
    }

    /**
     * @return array<string, mixed>
     */
    private function listItem(AssessmentAttempt $attempt): array
    {
        return [
            'id' => $attempt->id,
            'external_id' => $attempt->external_id,
            'user_id' => $attempt->user_id,
            'subject_id' => $attempt->subject_id,
            'status' => $attempt->status,
            'attempt_number' => $attempt->attempt_number,
            'started_at' => $attempt->started_at,
            'expires_at' => $attempt->expires_at,
            'completed_at' => $attempt->completed_at,
            'finished_at' => $attempt->finished_at,
            'earned_points' => $attempt->earned_points,
            'max_points' => $attempt->max_points,
            'percent' => $attempt->percent,
            'grade_code' => $attempt->grade_code,
            'needs_review' => $attempt->needs_review,
            'questions_count' => $attempt->questions_count,
            'source' => $attempt->source,
            'result' => $attempt->result,
            'subject' => $attempt->subject === null
                ? null
                : ['id' => $attempt->subject->id, 'name' => $attempt->subject->name],
            'user' => $attempt->user === null
                ? null
                : [
                    'id' => $attempt->user->id,
                    'name' => $attempt->user->name,
                    'email' => $attempt->user->email,
                ],
        ];
    }
}

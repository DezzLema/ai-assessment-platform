<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Concerns\EnsuresRoles;
use App\Http\Controllers\Controller;
use App\Models\AssessmentAttempt;
use App\Models\Direction;
use App\Models\Subject;
use App\Models\User;
use App\Services\AttemptScoringService;
use App\Support\MobilePresenter;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Carbon;
use Illuminate\Support\Collection;

/**
 * Статистика по попыткам. Считаем только завершённые: graded и completed.
 */
class AdminStatsController extends Controller
{
    use EnsuresRoles;

    private const FINISHED_STATUSES = ['graded', 'completed'];

    public function __construct(private AttemptScoringService $scoring) {}

    // Сводка по попыткам с учётом фильтров.
    public function __invoke(Request $request): JsonResponse
    {
        $this->ensureManager($request);

        $filters = $request->validate([
            'subject_id' => ['nullable', 'string', 'max:64'],
            'direction_id' => ['nullable', 'string', 'max:64'],
            'student_id' => ['nullable', 'string', 'max:64'],
            'from' => ['nullable', 'date'],
            'to' => ['nullable', 'date'],
        ]);

        $subjectId = empty($filters['subject_id'])
            ? null
            : $this->resolveId(Subject::class, $filters['subject_id'], 'external_id');

        $directionId = empty($filters['direction_id'])
            ? null
            : $this->resolveId(Direction::class, $filters['direction_id'], 'external_id');

        $studentId = empty($filters['student_id'])
            ? null
            : $this->resolveId(User::class, $filters['student_id'], 'external_id');

        $query = AssessmentAttempt::query()
            ->with([
                'subject:id,name,passing_score,external_id',
                'user:id,name,external_id,direction_id',
                'user.direction:id,external_id,name',
            ])
            ->whereIn('status', self::FINISHED_STATUSES);

        if ($subjectId !== null) {
            $query->where('subject_id', $subjectId);
        }

        if ($directionId !== null) {
            $query->whereHas('user', fn ($userQuery) => $userQuery->where('direction_id', $directionId));
        }

        if ($studentId !== null) {
            $query->where('user_id', $studentId);
        }

        if (! empty($filters['from'])) {
            $query->where('started_at', '>=', Carbon::parse($filters['from'])->startOfDay());
        }

        if (! empty($filters['to'])) {
            $query->where('started_at', '<=', Carbon::parse($filters['to'])->endOfDay());
        }

        $attempts = $query->get();

        return response()->json([
            'data' => [
                'totals' => $this->totals($attempts),
                'subjects' => $this->subjects($attempts),
                'directions' => $this->directions($attempts),
                'students' => $this->students($attempts),
            ],
        ]);
    }

    /**
     * Общие цифры: попытки, студенты, средний процент, распределение оценок.
     *
     * @param  Collection<int, AssessmentAttempt>  $attempts
     * @return array<string, mixed>
     */
    private function totals($attempts): array
    {
        $distribution = ['5' => 0, '4' => 0, '3' => 0, '2' => 0];

        foreach ($attempts as $attempt) {
            $code = $this->gradeCode($attempt);

            if (array_key_exists($code, $distribution)) {
                $distribution[$code]++;
            }
        }

        $percents = $attempts
            ->pluck('percent')
            ->filter(fn ($percent): bool => $percent !== null);

        return [
            'attempts' => $attempts->count(),
            'students' => $attempts->pluck('user_id')->unique()->count(),
            'averagePercent' => $percents->isEmpty()
                ? 0.0
                : round((float) $percents->avg(), 1),
            'gradeDistribution' => $distribution,
            'needsReview' => $attempts->filter(
                fn (AssessmentAttempt $attempt): bool => (bool) $attempt->needs_review
            )->count(),
        ];
    }

    /**
     * Разбивка по предметам.
     *
     * @param  Collection<int, AssessmentAttempt>  $attempts
     * @return list<array<string, mixed>>
     */
    private function subjects($attempts): array
    {
        return $attempts
            ->filter(fn (AssessmentAttempt $attempt): bool => $attempt->subject !== null)
            ->groupBy('subject_id')
            ->map(function ($group): array {
                /** @var AssessmentAttempt $first */
                $first = $group->first();
                $percents = $group->pluck('percent')->filter(
                    fn ($percent): bool => $percent !== null
                );

                return [
                    'id' => $first->subject?->external_id,
                    'title' => $first->subject?->name,
                    'attempts' => $group->count(),
                    'averagePercent' => $percents->isEmpty()
                        ? 0.0
                        : round((float) $percents->avg(), 1),
                    'students' => $group->pluck('user_id')->unique()->count(),
                ];
            })
            ->sortByDesc('attempts')
            ->values()
            ->all();
    }

    /**
     * Разбивка по направлениям.
     *
     * @param  Collection<int, AssessmentAttempt>  $attempts
     * @return list<array<string, mixed>>
     */
    private function directions($attempts): array
    {
        return $attempts
            ->groupBy(fn (AssessmentAttempt $attempt): string => (string) ($attempt->user?->direction_id ?? 'none'))
            ->map(function ($group): array {
                /** @var AssessmentAttempt $first */
                $first = $group->first();
                $direction = $first->user?->direction;
                $percents = $group->pluck('percent')->filter(
                    fn ($percent): bool => $percent !== null
                );

                return [
                    'id' => $direction?->external_id,
                    'title' => $direction?->name ?? 'Направление не указано',
                    'attempts' => $group->count(),
                    'students' => $group->pluck('user_id')->unique()->count(),
                    'averagePercent' => $percents->isEmpty()
                        ? 0.0
                        : round((float) $percents->avg(), 1),
                ];
            })
            ->sortByDesc('attempts')
            ->values()
            ->all();
    }

    // Разбивка по студентам.
    private function students($attempts): array
    {
        return $attempts
            ->groupBy('user_id')
            ->map(function ($group): array {
                /** @var AssessmentAttempt $first */
                $first = $group->first();
                $percents = $group->pluck('percent')->filter(
                    fn ($percent): bool => $percent !== null
                );

                $last = $group
                    ->map(fn (AssessmentAttempt $attempt) => $attempt->completed_at ?? $attempt->finished_at ?? $attempt->started_at)
                    ->filter()
                    ->sortDesc()
                    ->first();

                return [
                    'id' => $first->user?->external_id,
                    'fullName' => $first->user?->name,
                    'attempts' => $group->count(),
                    'averagePercent' => $percents->isEmpty()
                        ? 0.0
                        : round((float) $percents->avg(), 1),
                    'bestPercent' => $percents->isEmpty()
                        ? 0.0
                        : round((float) $percents->max(), 1),
                    'lastAttemptAt' => MobilePresenter::date($last),
                ];
            })
            ->sortByDesc('lastAttemptAt')
            ->values()
            ->all();
    }

    // Оценка попытки: сохранённая или посчитанная по проценту.
    private function gradeCode(AssessmentAttempt $attempt): string
    {
        if (is_string($attempt->grade_code) && $attempt->grade_code !== '') {
            return $attempt->grade_code;
        }

        // Пока ответ на проверке, оценку не выставляем.
        if ($attempt->needs_review && $attempt->percent === null) {
            return '';
        }

        return $this->scoring->gradeCode(
            $attempt->percent === null ? 0.0 : (float) $attempt->percent,
            $attempt->subject === null ? 60.0 : (float) $attempt->subject->passing_score
        );
    }

    /**
     * Ищет id по UUID или числовому значению.
     *
     * @param  class-string  $model
     */
    private function resolveId(string $model, string $value, string $uuidColumn): ?int
    {
        $query = $model::query()->where($uuidColumn, $value);

        if (ctype_digit($value)) {
            $query->orWhere('id', (int) $value);
        }

        $found = $query->first();

        // Неизвестный фильтр не должен превращаться в «показать всё».
        return $found === null ? 0 : (int) $found->getKey();
    }
}

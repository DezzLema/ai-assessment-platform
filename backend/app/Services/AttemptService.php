<?php

namespace App\Services;

use App\Exceptions\ExamFlowException;
use App\Models\AssessmentAttempt;
use App\Models\AttemptMessage;
use App\Models\AttemptQuestion;
use App\Models\Subject;
use App\Models\User;
use Carbon\CarbonInterface;
use Illuminate\Support\Carbon;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Str;

/**
 * Жизненный цикл попытки: старт, ответ/пропуск, завершение и лог диалога
 * (docs/exam-flow.md §3).
 *
 * Контроллеры отвечают только за HTTP: проверку владельца, валидацию полей
 * и форму ответа. Все правила сроков, лимитов и выбора вопросов — здесь.
 */
class AttemptService
{
    private const DEFAULT_QUESTIONS_COUNT = 10;

    private const DEFAULT_DURATION_MINUTES = 20;

    public function __construct(
        private AttemptScoringService $scoring,
        private QuestionGenerationService $questions
    ) {}

    /**
     * Начать попытку или вернуть уже активную.
     *
     * @return array{attempt: AssessmentAttempt, resumed: bool}
     *
     * @throws ExamFlowException window_closed / attempts_exhausted / no_questions / ai_unavailable
     */
    public function start(User $user, Subject $subject, string $source = 'web'): array
    {
        $now = now();

        $this->assertWindowOpen($subject, $now);
        $this->expireStaleAttempts($user, $subject, $now);

        $active = AssessmentAttempt::query()
            ->where('user_id', $user->id)
            ->where('subject_id', $subject->id)
            ->where('status', 'in_progress')
            ->where(function ($query) use ($now): void {
                $query->whereNull('expires_at')
                    ->orWhere('expires_at', '>', $now);
            })
            ->latest('id')
            ->first();

        if ($active !== null) {
            return [
                'attempt' => $active->load(['subject', 'user', 'questions.question', 'messages']),
                'resumed' => true,
            ];
        }

        $attemptsLimit = $subject->max_attempts;

        if ($attemptsLimit !== null && (int) $attemptsLimit > 0) {
            $finished = AssessmentAttempt::query()
                ->where('user_id', $user->id)
                ->where('subject_id', $subject->id)
                ->whereIn('status', ['graded', 'completed', 'expired'])
                ->count();

            if ($finished >= (int) $attemptsLimit) {
                throw ExamFlowException::attemptsExhausted();
            }
        }

        $expiresAt = $this->calculateExpiresAt($subject, $now);
        $questionsCount = max(1, (int) ($subject->questions_count ?: self::DEFAULT_QUESTIONS_COUNT));
        $blueprints = $this->buildQuestionBlueprints($subject, $questionsCount);

        $attempt = DB::transaction(function () use (
            $user,
            $subject,
            $source,
            $now,
            $expiresAt,
            $questionsCount,
            $blueprints
        ): AssessmentAttempt {
            $attemptNumber = AssessmentAttempt::query()
                ->where('user_id', $user->id)
                ->where('subject_id', $subject->id)
                ->count() + 1;

            $attempt = $user->assessmentAttempts()->create([
                'subject_id' => $subject->id,
                'status' => 'in_progress',
                'attempt_number' => $attemptNumber,
                'started_at' => $now,
                'expires_at' => $expiresAt,
                'questions_count' => count($blueprints),
                'source' => $source,
                'settings' => [
                    'questions_count' => $questionsCount,
                    'shuffle_questions' => (bool) $subject->shuffle_questions,
                ],
            ]);

            foreach ($blueprints as $index => $blueprint) {
                $question = $attempt->questions()->create([
                    'question_id' => $blueprint['question_id'],
                    'position' => $index + 1,
                    'text' => $blueprint['text'],
                    'points' => $blueprint['points'],
                    'max_score' => $blueprint['max_score'],
                    'status' => AttemptQuestion::STATUS_NOT_ANSWERED,
                    'source' => $blueprint['source'],
                ]);

                $this->logMessage(
                    $attempt,
                    'assistant',
                    $blueprint['text'],
                    [
                        'question' => [
                            'question' => $blueprint['text'],
                            'points' => $blueprint['points'],
                        ],
                        'position' => $question->position,
                        'attempt_question_id' => $question->external_id,
                    ],
                    'question',
                    $question->external_id
                );
            }

            $this->scoring->recalculate($attempt);

            return $attempt;
        });

        return [
            'attempt' => $attempt->load(['subject', 'user', 'questions.question', 'messages']),
            'resumed' => false,
        ];
    }

    /**
     * Ответить на вопрос или пропустить его. Повторный ответ перезаписывает
     * предыдущий и пересчитывает балл.
     */
    public function answer(
        AttemptQuestion $question,
        ?string $answer,
        bool $skip = false,
        bool $logMessages = true
    ): AttemptQuestion {
        $attempt = $question->attempt;

        $this->assertAnswerable($attempt);

        $answer = $answer === null ? null : trim($answer);
        $skip = $skip || $answer === null || $answer === '';

        if ($skip) {
            $question = $this->scoring->markSkipped($question);

            if ($logMessages) {
                $this->logMessage(
                    $attempt,
                    'user',
                    'Вопрос пропущен.',
                    [
                        'skipped' => true,
                        'position' => $question->position,
                        'attempt_question_id' => $question->external_id,
                    ],
                    'answer',
                    $question->external_id
                );
            }
        } else {
            $question = $this->scoring->grade($question, (string) $answer);

            if ($logMessages) {
                $this->logMessage(
                    $attempt,
                    'user',
                    (string) $answer,
                    [
                        'position' => $question->position,
                        'attempt_question_id' => $question->external_id,
                    ],
                    'answer',
                    $question->external_id
                );

                $this->logMessage(
                    $attempt,
                    'assistant',
                    (string) ($question->feedback ?? 'Ответ принят.'),
                    [
                        'score' => $question->score,
                        'position' => $question->position,
                        'needs_review' => $question->needsReview(),
                    ],
                    'feedback',
                    $question->external_id
                );
            }
        }

        $this->scoring->recalculate($attempt);

        return $question->refresh();
    }

    /**
     * Завершить попытку: неотвеченные вопросы получают 0, статус — graded.
     */
    public function complete(AssessmentAttempt $attempt): AssessmentAttempt
    {
        if (! $attempt->isInProgress()) {
            throw ExamFlowException::alreadyCompleted();
        }

        // После дедлайна попытка не становится «сданной»: она закрывается
        // как expired, но баллы за уже данные ответы всё равно считаются.
        if ($attempt->isExpired()) {
            $attempt = $this->markExpired($attempt);

            $this->logMessage(
                $attempt,
                'system',
                'Время попытки истекло: ответы после дедлайна не принимаются.',
                [],
                'system'
            );

            return $attempt->load(['subject', 'user', 'questions.question', 'messages']);
        }

        $now = now();
        $duration = $attempt->started_at === null
            ? null
            : max(0, $now->getTimestamp() - $attempt->started_at->getTimestamp());

        $attempt->forceFill([
            'status' => 'graded',
            'completed_at' => $now,
            'submitted_at' => $attempt->submitted_at ?? $now,
            'finished_at' => $now,
            'duration_seconds' => $duration,
        ])->save();

        $attempt = $this->scoring->recalculate($attempt->refresh(), true);

        $this->logMessage(
            $attempt,
            'assistant',
            sprintf(
                'Попытка завершена. Набрано %s из %s баллов (%s%%), оценка %s.',
                $this->formatScore($attempt->earned_points),
                $this->formatScore($attempt->max_points),
                $this->formatScore($attempt->percent),
                (string) ($attempt->grade_code ?? '2')
            ),
            [
                'result' => [
                    'earned_points' => $attempt->earned_points,
                    'max_points' => $attempt->max_points,
                    'percent' => $attempt->percent,
                    'grade_code' => $attempt->grade_code,
                    'needs_review' => (bool) $attempt->needs_review,
                ],
            ],
            'system'
        );

        return $attempt->load(['subject', 'user', 'questions.question', 'messages']);
    }

    public function remainingSeconds(AssessmentAttempt $attempt): int
    {
        if ($attempt->expires_at === null) {
            return 0;
        }

        return max(0, $attempt->expires_at->getTimestamp() - now()->getTimestamp());
    }

    /**
     * Записать сообщение диалога попытки.
     *
     * @param  array<string, mixed>  $metadata
     */
    public function logMessage(
        AssessmentAttempt $attempt,
        string $role,
        string $content,
        array $metadata = [],
        string $messageType = 'feedback',
        ?string $questionExternalId = null
    ): AttemptMessage {
        $sequence = (int) $attempt->messages()->max('sequence') + 1;

        return $attempt->messages()->create([
            'external_id' => (string) Str::uuid(),
            'sequence' => $sequence,
            'role' => $role,
            'message_type' => $messageType,
            'question_external_id' => $questionExternalId,
            'content' => $content !== '' ? $content : 'Вопрос пропущен.',
            'content_format' => 'text',
            'metadata' => $metadata === [] ? null : $metadata,
        ]);
    }

    /**
     * Вопрос, к которому относится «текущее» действие: первый неотвеченный,
     * затем первый пропущенный, затем последний в попытке.
     */
    public function currentQuestion(AssessmentAttempt $attempt): ?AttemptQuestion
    {
        return $attempt->questions()
            ->where('status', AttemptQuestion::STATUS_NOT_ANSWERED)
            ->orderBy('position')
            ->first()
            ?? $attempt->questions()
                ->where('status', AttemptQuestion::STATUS_SKIPPED)
                ->orderBy('position')
                ->first()
            ?? $attempt->questions()->orderByDesc('position')->first();
    }

    /**
     * Проверка, что на попытку ещё можно отвечать.
     */
    public function assertAnswerable(AssessmentAttempt $attempt): void
    {
        if (! $attempt->isInProgress()) {
            throw ExamFlowException::alreadyCompleted();
        }

        if ($attempt->isExpired()) {
            throw ExamFlowException::attemptExpired();
        }
    }

    private function assertWindowOpen(Subject $subject, \DateTimeInterface $now): void
    {
        $timestamp = $now->getTimestamp();

        if ($subject->available_from !== null && $subject->available_from->getTimestamp() > $timestamp) {
            throw ExamFlowException::windowClosed(
                'Попытка ещё недоступна: окно проведения не началось.'
            );
        }

        if ($subject->available_until !== null && $subject->available_until->getTimestamp() < $timestamp) {
            throw ExamFlowException::windowClosed(
                'Попытка недоступна: срок проведения истёк.'
            );
        }
    }

    /**
     * Закрыть попытку как expired, если срок уже истёк.
     */
    public function expireIfNeeded(AssessmentAttempt $attempt): AssessmentAttempt
    {
        if ($attempt->isInProgress() && $attempt->isExpired()) {
            return $this->markExpired($attempt);
        }

        return $attempt;
    }

    private function markExpired(AssessmentAttempt $attempt): AssessmentAttempt
    {
        $now = now();

        $attempt->forceFill([
            'status' => 'expired',
            'completed_at' => $now,
            'finished_at' => $now,
        ])->save();

        return $this->scoring->recalculate($attempt, true);
    }

    /**
     * Просроченные незавершённые попытки фиксируются как expired и
     * пересчитываются, чтобы их результат не «висел» в прогрессе.
     */
    private function expireStaleAttempts(User $user, Subject $subject, \DateTimeInterface $now): void
    {
        $stale = AssessmentAttempt::query()
            ->where('user_id', $user->id)
            ->where('subject_id', $subject->id)
            ->where('status', 'in_progress')
            ->whereNotNull('expires_at')
            ->where('expires_at', '<=', $now)
            ->get();

        foreach ($stale as $attempt) {
            $this->markExpired($attempt);
        }
    }

    private function calculateExpiresAt(Subject $subject, \DateTimeInterface $now): CarbonInterface
    {
        $duration = max(1, (int) ($subject->duration_minutes ?: self::DEFAULT_DURATION_MINUTES));
        $expiresAt = Carbon::instance($now)->addMinutes($duration);

        if ($subject->available_until !== null && $subject->available_until->getTimestamp() < $expiresAt->getTimestamp()) {
            $expiresAt = $subject->available_until->copy();
        }

        if ($expiresAt->getTimestamp() <= $now->getTimestamp()) {
            throw ExamFlowException::windowClosed(
                'Попытка недоступна: срок проведения истёк.'
            );
        }

        return $expiresAt;
    }

    /**
     * Снимок вопросов для новой попытки: банк предмета либо генерация
     * по материалу, если банк пуст.
     *
     * @return list<array{question_id:?int, text:string,
     *                    points:list<array{position:int,text:string,quote:?string,weight:float}>,
     *                    max_score:float, source:string}>
     */
    private function buildQuestionBlueprints(Subject $subject, int $count): array
    {
        $bank = $subject->questions()
            ->whereNull('deleted_at')
            ->where('status', 'active')
            ->with('points')
            ->orderBy('id')
            ->get();

        if ($bank->isNotEmpty()) {
            $selected = $subject->shuffle_questions
                ? $bank->shuffle()->values()
                : $bank->values();

            return $selected
                ->take($count)
                ->map(fn ($question): array => [
                    'question_id' => $question->id,
                    'text' => (string) $question->text,
                    'points' => AttemptScoringService::snapshotPoints($question->points),
                    'max_score' => max(0.01, (float) ($question->max_score ?: 1)),
                    'source' => AttemptQuestion::SOURCE_BANK,
                ])
                ->values()
                ->all();
        }

        return array_map(
            fn (array $blueprint): array => [
                'question_id' => null,
                'text' => $blueprint['text'],
                'points' => $blueprint['points'],
                'max_score' => $blueprint['maxScore'],
                'source' => AttemptQuestion::SOURCE_GENERATED,
            ],
            $this->questions->generateFromMaterial($subject, $count)
        );
    }

    private function formatScore(float|int|string|null $value): string
    {
        if ($value === null) {
            return '0';
        }

        return rtrim(rtrim(number_format((float) $value, 2, '.', ''), '0'), '.');
    }
}

<?php

namespace App\Support;

use App\Models\AssessmentAttempt;
use App\Models\AttemptMessage;
use App\Models\AttemptQuestion;
use App\Models\Question;

/**
 * Единое представление попытки для web, Android и iOS
 * (docs/exam-flow.md §4–§5).
 *
 * Ключи — camelCase, ID — публичные UUID, даты — ISO-8601 UTC. Один и тот же
 * presenter используют веб-контроллер, мобильный API и офлайн-снимок, поэтому
 * клиенты видят идентичные структуры.
 */
class AttemptPresenter
{
    /**
     * @return array<string, mixed>
     */
    public static function attempt(AssessmentAttempt $attempt, bool $withMessages = true): array
    {
        $attempt->loadMissing([
            'subject',
            'user',
            'assessment',
            'questions.question',
            'messages',
        ]);

        $counters = self::counters($attempt);

        $data = [
            'id' => $attempt->external_id,
            'userId' => $attempt->user?->external_id,
            'userName' => $attempt->user?->name,
            'userEmail' => $attempt->user?->email,
            'user' => $attempt->user === null ? null : [
                'id' => $attempt->user->external_id,
                'name' => $attempt->user->name,
                'email' => $attempt->user->email,
            ],
            'subjectId' => $attempt->subject?->external_id,
            'subjectTitle' => $attempt->subject?->name,
            'subject' => $attempt->subject === null ? null : [
                'id' => $attempt->subject->external_id,
                'title' => $attempt->subject->name,
            ],
            'assessmentId' => $attempt->assessment?->external_id,
            'assessmentTitle' => $attempt->assessment?->name,
            'assessment' => $attempt->assessment === null ? null : MobilePresenter::assessment($attempt->assessment),
            'attemptNumber' => (int) $attempt->attempt_number,
            'status' => $attempt->status,
            'source' => $attempt->source,
            'startedAt' => MobilePresenter::date($attempt->started_at),
            'expiresAt' => MobilePresenter::date($attempt->expires_at),
            'remainingSeconds' => self::remainingSeconds($attempt),
            'submittedAt' => MobilePresenter::date($attempt->submitted_at),
            'finishedAt' => MobilePresenter::date($attempt->finished_at),
            'completedAt' => MobilePresenter::date($attempt->completed_at),
            'durationSeconds' => $attempt->duration_seconds,
            'questionsCount' => $counters['questionsCount'],
            'answeredCount' => $counters['answeredCount'],
            'skippedCount' => $counters['skippedCount'],
            'unansweredCount' => $counters['unansweredCount'],
            'currentPosition' => $counters['currentPosition'],
            'earnedPoints' => $attempt->earned_points === null ? null : (float) $attempt->earned_points,
            'maxPoints' => $attempt->max_points === null ? null : (float) $attempt->max_points,
            'percent' => $attempt->percent === null ? null : (float) $attempt->percent,
            'gradeCode' => $attempt->grade_code,
            'needsReview' => (bool) $attempt->needs_review,
            'result' => self::result($attempt),
            'questions' => $attempt->questions
                ->map(fn (AttemptQuestion $question): array => self::question($question))
                ->all(),
        ];

        if ($withMessages) {
            /*
             * В журнале диалога сообщение «Ожидает проверки» создаётся до
             * проверки. Для старых попыток подменяем его актуальным
             * комментарием модели, чтобы клиент не показывал ожидание.
             */
            $gradedQuestions = $attempt->questions->sortBy('position')->values();
            $feedbackIndex = 0;

            $data['messages'] = $attempt->messages
                ->sortBy('sequence')
                ->map(function (AttemptMessage $message) use ($gradedQuestions, &$feedbackIndex): array {
                    $item = MobilePresenter::message($message);

                    if ($message->message_type === 'feedback') {
                        $question = $gradedQuestions[$feedbackIndex] ?? null;
                        $feedbackIndex++;

                        if ($question !== null
                            && is_string($question->feedback)
                            && $question->feedback !== ''
                        ) {
                            $item['content'] = $question->feedback;
                        }
                    }

                    return $item;
                })
                ->values()
                ->all();
        }

        return $data;
    }

    /**
     * Ответ на вопрос/пропуск: обновлённый вопрос + счётчики + итоги.
     *
     * @return array<string, mixed>
     */
    public static function answer(AssessmentAttempt $attempt, AttemptQuestion $question): array
    {
        $attempt->loadMissing(['subject', 'questions.question']);
        $counters = self::counters($attempt);

        return [
            'attemptId' => $attempt->external_id,
            'question' => self::question($question->loadMissing('question')),
            'answeredCount' => $counters['answeredCount'],
            'skippedCount' => $counters['skippedCount'],
            'unansweredCount' => $counters['unansweredCount'],
            'questionsCount' => $counters['questionsCount'],
            'currentPosition' => $counters['currentPosition'],
            'earnedPoints' => $attempt->earned_points === null ? null : (float) $attempt->earned_points,
            'maxPoints' => $attempt->max_points === null ? null : (float) $attempt->max_points,
            'percent' => $attempt->percent === null ? null : (float) $attempt->percent,
            'gradeCode' => $attempt->grade_code,
            'needsReview' => (bool) $attempt->needs_review,
        ];
    }

    /**
     * Клиентский снимок попытки, в котором вопросы заменены на проверенные
     * сервером: иначе клиенты показывали «Ожидает проверки» и нули из
     * исходного снимка, хотя сервер уже всё проверил.
     *
     * @return array<string, mixed>|null
     */
    private static function result(AssessmentAttempt $attempt): ?array
    {
        if (! is_array($attempt->result)) {
            return null;
        }

        $questions = $attempt->questions
            ->sortBy('position')
            ->values()
            ->map(function (AttemptQuestion $question): array {
                $item = self::question($question);
                $item['points'] = is_array($question->points) ? $question->points : [];
                $item['answerStatus'] = match ($question->status) {
                    AttemptQuestion::STATUS_ANSWERED => 'submitted',
                    AttemptQuestion::STATUS_SKIPPED => 'skipped',
                    default => 'unanswered',
                };
                $item['pointResults'] = self::pointResults($question);

                return $item;
            })
            ->all();

        $result = $attempt->result;
        $result['questions'] = $questions;
        $result['earnedPoints'] = $attempt->earned_points === null ? null : (float) $attempt->earned_points;
        $result['maxPoints'] = $attempt->max_points === null ? null : (float) $attempt->max_points;
        $result['percent'] = $attempt->percent === null ? null : (float) $attempt->percent;
        $result['gradeCode'] = $attempt->grade_code;
        $result['needsReview'] = (bool) $attempt->needs_review;

        return $result;
    }

    /**
     * @return array<string, mixed>
     */
    public static function question(AttemptQuestion $question): array
    {
        return [
            'id' => $question->external_id,
            'position' => (int) $question->position,
            'questionId' => $question->relationLoaded('question')
                ? $question->question?->external_id
                : null,
            'text' => $question->text,
            'maxScore' => (float) $question->max_score,
            'status' => $question->status,
            'answer' => $question->answer,
            'score' => $question->score === null ? null : (float) $question->score,
            'feedback' => $question->feedback,
            'source' => $question->source,
            'needsReview' => $question->needsReview(),
            'points' => array_values(array_map(static function ($point, $index): array {
                $point = is_array($point) ? $point : [];

                return [
                    'position' => (int) ($point['position'] ?? $index + 1),
                    'text' => (string) ($point['text'] ?? ''),
                    'quote' => isset($point['quote']) ? (string) $point['quote'] : null,
                    'weight' => (float) ($point['weight'] ?? 1),
                ];
            }, self::points($question), array_keys(self::points($question)))),
            'pointResults' => self::pointResults($question),
            'answeredAt' => MobilePresenter::date($question->answered_at),
            'skippedAt' => MobilePresenter::date($question->skipped_at),
            'visitedAt' => MobilePresenter::date($question->visited_at),
        ];
    }

    /**
     * Решение ИИ по каждому ключевому пункту: full/partial/none и цитата
     * из ответа, на которой основано решение.
     *
     * @return array<int, array<string, mixed>>
     */
    private static function pointResults(AttemptQuestion $question): array
    {
        if (! is_array($question->point_results)) {
            return [];
        }

        return array_values(array_map(static function ($result, $index): array {
            $result = is_array($result) ? $result : [];

            return [
                'position' => (int) ($result['position'] ?? $index + 1),
                'text' => (string) ($result['text'] ?? ''),
                'weight' => (float) ($result['weight'] ?? 1),
                'status' => in_array(($result['status'] ?? ''), ['full', 'partial', 'none'], true)
                    ? $result['status']
                    : 'none',
                'evidence' => (string) ($result['evidence'] ?? ''),
            ];
        }, $question->point_results, array_keys($question->point_results)));
    }

    /**
     * Ключевые пункты вопроса. В старых клиентских снимках их нет —
     * подставляем из банка по тексту, чтобы разбор попытки не терял пункты.
     *
     * @return array<int, array<string, mixed>>
     */
    private static function points(AttemptQuestion $question): array
    {
        if (is_array($question->points) && $question->points !== []) {
            return $question->points;
        }

        $attempt = $question->relationLoaded('attempt')
            ? $question->attempt
            : $question->attempt()->first();

        if ($attempt === null || trim((string) $question->text) === '') {
            return [];
        }

        $bank = Question::query()
            ->with('points')
            ->where('subject_id', $attempt->subject_id)
            ->where('text', $question->text)
            ->first();

        if ($bank === null) {
            return [];
        }

        return $bank->points
            ->map(fn ($point): array => [
                'position' => (int) $point->position,
                'text' => (string) $point->text,
                'quote' => $point->quote,
                'weight' => (float) $point->weight,
            ])
            ->all();
    }

    /**
     * Счётчики прогресса и текущая позиция для навигации по вопросам.
     *
     * @return array{questionsCount:int, answeredCount:int, skippedCount:int,
     *               unansweredCount:int, currentPosition:int}
     */
    public static function counters(AssessmentAttempt $attempt): array
    {
        $questions = $attempt->relationLoaded('questions')
            ? $attempt->questions
            : $attempt->questions()->get();

        $total = $questions->count();
        $answered = $questions->where('status', AttemptQuestion::STATUS_ANSWERED)->count();
        $skipped = $questions->where('status', AttemptQuestion::STATUS_SKIPPED)->count();
        $unanswered = $questions->where('status', AttemptQuestion::STATUS_NOT_ANSWERED)->count();

        $current = $questions
            ->where('status', AttemptQuestion::STATUS_NOT_ANSWERED)
            ->sortBy('position')
            ->first();

        if ($current === null) {
            $current = $questions
                ->where('status', AttemptQuestion::STATUS_SKIPPED)
                ->sortBy('position')
                ->first();
        }

        $currentPosition = $current?->position ?? ($total > 0 ? $total : 1);

        return [
            'questionsCount' => $total > 0 ? $total : (int) $attempt->questions_count,
            'answeredCount' => $answered,
            'skippedCount' => $skipped,
            'unansweredCount' => $unanswered,
            'currentPosition' => (int) $currentPosition,
        ];
    }

    public static function remainingSeconds(AssessmentAttempt $attempt): int
    {
        if ($attempt->expires_at === null) {
            return 0;
        }

        return max(0, $attempt->expires_at->getTimestamp() - now()->getTimestamp());
    }
}

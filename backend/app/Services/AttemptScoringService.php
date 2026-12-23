<?php

namespace App\Services;

use App\Models\AssessmentAttempt;
use App\Models\AttemptQuestion;
use App\Models\QuestionPoint;
use Illuminate\Support\Collection;
use Throwable;

/**
 * Проверка ответов и подсчёт итогов попытки (docs/exam-flow.md §3).
 *
 * Если у вопроса есть ключевые пункты — балл считается детерминированно:
 * сумма весов зачтённых пунктов / сумма всех весов × max_score. Только
 * когда пунктов нет, вызывается ИИ-сервис; его недоступность не блокирует
 * попытку, а помечает ответ как «на проверку».
 */
class AttemptScoringService
{
    /** Служебные слова, которые не несут смысла при сверке пунктов. */
    private const STOPWORDS = [
        'без', 'более', 'бы', 'был', 'была', 'были', 'было', 'быть', 'в', 'вам',
        'вас', 'весь', 'вот', 'все', 'всегда', 'всего', 'всех', 'вы', 'где', 'да',
        'даже', 'для', 'до', 'его', 'ее', 'ей', 'ему', 'если', 'есть', 'еще', 'же',
        'за', 'затем', 'и', 'из', 'или', 'им', 'иногда', 'их', 'к', 'как', 'какая',
        'какие', 'какой', 'когда', 'который', 'кроме', 'кто', 'ли', 'либо', 'между',
        'менее', 'место', 'мне', 'много', 'может', 'можно', 'мы', 'на', 'над',
        'надо', 'наиболее', 'например', 'нас', 'не', 'него', 'нее', 'ней', 'нельзя',
        'нет', 'ни', 'них', 'но', 'ну', 'о', 'об', 'один', 'он', 'она', 'они', 'оно',
        'от', 'очень', 'по', 'под', 'после', 'потом', 'потому', 'поэтому', 'при',
        'про', 'раз', 'с', 'сам', 'свою', 'себе', 'себя', 'сейчас', 'со', 'среди',
        'так', 'такая', 'такие', 'такой', 'там', 'те', 'тем', 'теперь', 'то', 'тогда',
        'того', 'тоже', 'той', 'только', 'том', 'тот', 'тут', 'у', 'уже', 'хотя',
        'чего', 'чей', 'чем', 'через', 'что', 'чтобы', 'чуть', 'эта', 'эти', 'это',
        'этого', 'этой', 'этом', 'этот', 'эту', 'я',
    ];

    public function __construct(private AiAgentClient $aiAgent) {}

    /**
     * Проверить один ответ и записать балл, статус и комментарий.
     *
     * @param  string  $answer  уже очищенный непустой ответ
     */
    public function grade(AttemptQuestion $question, string $answer): AttemptQuestion
    {
        $answer = trim($answer);

        $question->forceFill([
            'answer' => $answer,
            'status' => AttemptQuestion::STATUS_ANSWERED,
            'answered_at' => now(),
            'skipped_at' => null,
            'visited_at' => $question->visited_at ?? now(),
        ]);

        $points = $question->pointSnapshot();

        /*
         * Основная проверка — облачная модель: она оценивает каждый ключевой
         * пункт (full/partial/none) и пишет комментарий студенту. Если ИИ
         * недоступен, для вопросов с пунктами работает детерминированная
         * сверка по словам, чтобы ответ не потерялся.
         */
        if ($points !== []) {
            $graded = $this->gradePointsWithAi($question, $answer, $points);

            if ($graded !== null) {
                return $graded;
            }

            $coverage = $this->pointsCoverage($answer, $points);
            $maxScore = max(0.0, (float) $question->max_score);

            $pointResults = [];

            foreach (array_values($points) as $index => $point) {
                $position = (int) ($point['position'] ?? $index + 1);

                $pointResults[] = [
                    'position' => $position,
                    'text' => (string) ($point['text'] ?? ''),
                    'weight' => (float) ($point['weight'] ?? 1),
                    'status' => in_array($position, $coverage['covered'], true) ? 'full' : 'none',
                    'evidence' => '',
                ];
            }

            $question->forceFill([
                'score' => round($maxScore * $coverage['fraction'], 2),
                'feedback' => $this->coverageFeedback($coverage),
                'point_results' => $pointResults,
            ])->save();

            return $question->refresh();
        }

        return $this->gradeWithAi($question, $answer);
    }

    /**
     * Проверка ответа по ключевым пунктам силами облачной модели.
     *
     * @param  list<array{position:int,text:string,quote:?string,weight:float}>  $points
     */
    private function gradePointsWithAi(
        AttemptQuestion $question,
        string $answer,
        array $points
    ): ?AttemptQuestion {
        $maxScore = max(0.0, (float) $question->max_score);

        $payloadPoints = [];

        foreach (array_values($points) as $index => $point) {
            $payloadPoints[] = [
                'id' => $index + 1,
                'text' => (string) $point['text'],
                'quote' => $point['quote'] ?? '',
            ];
        }

        $response = null;
        $lastError = null;

        // Облачный провайдер иногда отвечает 503 на серию запросов подряд.
        // Повторяем с паузой, чтобы не превращать временный сбой в нулевой балл.
        for ($attempt = 1; $attempt <= 3; $attempt++) {
            try {
                $response = $this->aiAgent->gradeAnswer([
                    'question' => [
                        'question' => $question->text,
                        'points' => $payloadPoints,
                    ],
                    'answer' => $answer,
                ]);
                $lastError = null;
                break;
            } catch (Throwable $error) {
                $lastError = $error;
                if ($attempt < 3) {
                    usleep(700000 * $attempt);
                }
            }
        }

        if ($lastError !== null || $response === null) {
            report($lastError ?? new \RuntimeException('ИИ не вернул ответ при проверке.'));

            // Не подменяем сбой модели нулём: помечаем ответ как ожидающий
            // проверки, чтобы студент не получил ложную двойку.
            $question->forceFill([
                'score' => null,
                'feedback' => 'Не удалось автоматически проверить ответ. '
                    .'Попытка отправлена на проверку.',
                'point_results' => [],
            ])->save();

            return $question->refresh();
        }

        $data = $response['data'] ?? null;

        if (! is_array($data) || ! is_numeric($data['score'] ?? null)) {
            return null;
        }

        // Модель не смогла разобрать ответ — не выдумываем балл, отдаём
        // детерминированной сверке или помечаем «на проверку».
        if (($data['needs_review'] ?? false) === true) {
            return null;
        }

        $fraction = max(0.0, min(1.0, (float) $data['score']));
        $comment = trim((string) ($data['comment'] ?? ''));

        $statuses = [];

        foreach ((array) ($data['points'] ?? []) as $graded) {
            if (is_array($graded) && isset($graded['id'])) {
                $statuses[(int) $graded['id']] = $graded;
            }
        }

        $pointResults = [];

        foreach (array_values($points) as $index => $point) {
            $graded = $statuses[$index + 1] ?? [];
            $status = (string) ($graded['status'] ?? 'none');
            $validStatus = in_array($status, ['full', 'partial', 'none'], true);

            $pointResults[] = [
                'position' => (int) ($point['position'] ?? $index + 1),
                'text' => (string) ($point['text'] ?? ''),
                'weight' => (float) ($point['weight'] ?? 1),
                'status' => $validStatus ? $status : 'none',
                'evidence' => $validStatus ? (string) ($graded['evidence'] ?? '') : '',
            ];
        }

        $question->forceFill([
            'score' => round($maxScore * $fraction, 2),
            'feedback' => $comment !== ''
                ? $comment
                : 'Зачтено '.round($fraction * 100).'% ответа.',
            'point_results' => $pointResults,
        ])->save();

        return $question->refresh();
    }

    /**
     * Оценка без ключевых пунктов — только через ИИ-сервис.
     * При недоступности ИИ балл остаётся null, попытка требует проверки.
     */
    private function gradeWithAi(AttemptQuestion $question, string $answer): AttemptQuestion
    {
        $maxScore = max(0.0, (float) $question->max_score);

        try {
            $response = $this->aiAgent->gradeAnswer([
                'question' => [
                    'question' => $question->text,
                    'points' => [],
                ],
                'answer' => $answer,
            ]);

            $data = $response['data'] ?? null;

            if (! is_array($data) || ! is_numeric($data['score'] ?? null)) {
                throw new \UnexpectedValueException('ИИ-сервис вернул некорректную оценку.');
            }

            $fraction = max(0.0, min(1.0, (float) $data['score']));
            $comment = trim((string) ($data['comment'] ?? ''));

            $question->forceFill([
                'score' => round($maxScore * $fraction, 2),
                'feedback' => $comment !== ''
                    ? $comment
                    : 'Ответ проверен. Зачтено '.round($fraction * 100).'% ответа.',
            ])->save();
        } catch (Throwable) {
            $question->forceFill([
                'score' => null,
                'feedback' => 'Не удалось автоматически проверить ответ. '
                    .'Работа отправлена преподавателю на проверку.',
            ])->save();
        }

        return $question->refresh();
    }

    /**
     * Зафиксировать пропуск: балл 0, ответ очищается.
     */
    public function markSkipped(AttemptQuestion $question): AttemptQuestion
    {
        $question->forceFill([
            'status' => AttemptQuestion::STATUS_SKIPPED,
            'answer' => null,
            'score' => 0,
            'feedback' => null,
            'point_results' => null,
            'skipped_at' => now(),
            'visited_at' => $question->visited_at ?? now(),
        ])->save();

        return $question->refresh();
    }

    /**
     * Пересчитать итоги попытки по её вопросам.
     *
     * @param  bool  $zeroUnanswered  при завершении неотвеченные вопросы дают 0
     */
    public function recalculate(AssessmentAttempt $attempt, bool $zeroUnanswered = false): AssessmentAttempt
    {
        if ($zeroUnanswered) {
            $attempt->questions()
                ->where('status', AttemptQuestion::STATUS_NOT_ANSWERED)
                ->update(['score' => 0, 'updated_at' => now()]);
        }

        $questions = $attempt->questions()->get();
        $passingScore = $attempt->assessment?->passing_score
            ?? $attempt->subject?->passing_score;

        $summary = $this->summarize($questions, $passingScore === null ? 60.0 : (float) $passingScore);

        $attempt->forceFill([
            'earned_points' => $summary['earnedPoints'],
            'max_points' => $summary['maxPoints'],
            'percent' => $summary['percent'],
            'grade_code' => $summary['gradeCode'],
            'needs_review' => $summary['needsReview'],
            'questions_count' => $summary['questionsCount'] > 0
                ? $summary['questionsCount']
                : (int) $attempt->questions_count,
        ])->save();

        return $attempt->refresh();
    }

    /**
     * Итоги по набору вопросов без записи в БД.
     *
     * @param  Collection<int, AttemptQuestion>  $questions
     * @return array{earnedPoints: float, maxPoints: float, percent: ?float,
     *               gradeCode: ?string, needsReview: bool, questionsCount: int}
     */
    public function summarize(Collection $questions, float $passingScore): array
    {
        $maxPoints = 0.0;
        $earnedPoints = 0.0;
        $unscored = 0;

        foreach ($questions as $question) {
            $maxPoints += max(0.0, (float) $question->max_score);

            if ($question->score === null) {
                $unscored++;

                continue;
            }

            $earnedPoints += max(0.0, (float) $question->score);
        }

        $maxPoints = round($maxPoints, 2);
        $earnedPoints = round($earnedPoints, 2);
        $percent = $maxPoints > 0
            ? round($earnedPoints / $maxPoints * 100, 2)
            : 0.0;

        $needsReview = $questions->contains(
            fn (AttemptQuestion $question): bool => $question->needsReview()
        );

        /*
         * Пока часть ответов не проверена, итоговый процент и оценка были бы
         * ложными (за непроверенный ответ начислялся ноль). Отдаём null:
         * клиенты показывают «Ожидает проверки» вместо 0% и двойки.
         */
        if ($needsReview && $unscored > 0) {
            return [
                'earnedPoints' => $earnedPoints,
                'maxPoints' => $maxPoints,
                'percent' => null,
                'gradeCode' => null,
                'needsReview' => true,
                'questionsCount' => $questions->count(),
            ];
        }

        return [
            'earnedPoints' => $earnedPoints,
            'maxPoints' => $maxPoints,
            'percent' => $percent,
            'gradeCode' => $this->gradeCode($percent, $passingScore),
            'needsReview' => $needsReview,
            'questionsCount' => $questions->count(),
        ];
    }

    /**
     * Шкала 5/4/3/2 от процента. `passing_score` задаёт порог «3»
     * (по умолчанию 60); «4» начинается с 75%, «5» — с 90%.
     */
    public function gradeCode(?float $percent, ?float $passingScore = null): string
    {
        $percent = $percent === null ? 0.0 : max(0.0, min(100.0, $percent));
        $pass = $passingScore === null ? 60.0 : max(0.0, min(100.0, $passingScore));
        $four = max(75.0, $pass);
        $five = max(90.0, $pass);

        if ($percent >= $five) {
            return '5';
        }

        if ($percent >= $four) {
            return '4';
        }

        if ($percent >= $pass) {
            return '3';
        }

        return '2';
    }

    /**
     * Сверка ответа с ключевыми пунктами.
     *
     * Пункт зачитывается, если в ответе есть достаточное перекрытие
     * значимых слов (не менее 75%, минимум два слова). Это устойчиво
     * к падежам, порядку слов, знакам препинания и «ё».
     *
     * @param  list<array{position:int,text:string,quote:?string,weight:float}>  $points
     * @return array{fraction: float, matchedWeight: float, totalWeight: float,
     *               covered: list<int>, missing: list<int>}
     */
    public function pointsCoverage(string $answer, array $points): array
    {
        $answerStems = $this->stems($answer);
        $totalWeight = 0.0;
        $matchedWeight = 0.0;
        $covered = [];
        $missing = [];

        foreach ($points as $point) {
            $text = trim((string) ($point['text'] ?? ''));
            $position = (int) ($point['position'] ?? 0);
            $weight = isset($point['weight']) && is_numeric($point['weight'])
                ? (float) $point['weight']
                : 1.0;

            if ($weight <= 0) {
                $weight = 1.0;
            }

            $pointStems = $this->stems($text);

            if ($pointStems === []) {
                // Пункт без значимых слов не может быть зачтён: он не даёт
                // проверяемого признака ответа.
                $totalWeight += $weight;
                $missing[] = $position;

                continue;
            }

            $matched = 0;

            foreach ($pointStems as $stem) {
                if (in_array($stem, $answerStems, true)) {
                    $matched++;
                }
            }

            $needed = count($pointStems) === 1
                ? 1
                : max(2, (int) ceil(count($pointStems) * 0.75));

            $totalWeight += $weight;

            if ($matched >= $needed) {
                $matchedWeight += $weight;
                $covered[] = $position;
            } else {
                $missing[] = $position;
            }
        }

        return [
            'fraction' => $totalWeight > 0 ? $matchedWeight / $totalWeight : 0.0,
            'matchedWeight' => $matchedWeight,
            'totalWeight' => $totalWeight,
            'covered' => $covered,
            'missing' => $missing,
        ];
    }

    /**
     * @param  array{fraction: float, matchedWeight: float, totalWeight: float,
     *               covered: list<int>, missing: list<int>}  $coverage
     */
    private function coverageFeedback(array $coverage): string
    {
        $total = count($coverage['covered']) + count($coverage['missing']);
        $covered = count($coverage['covered']);

        $feedback = "Зачтено ключевых пунктов: {$covered} из {$total}.";

        if ($coverage['missing'] !== []) {
            $feedback .= ' Некоторые пункты не раскрыты.';
        }

        return $feedback;
    }

    /**
     * Значимые основы слов ответа.
     *
     * @return list<string>
     */
    private function stems(string $text): array
    {
        $tokens = preg_split('/\s+/u', $this->normalize($text), -1, PREG_SPLIT_NO_EMPTY) ?: [];
        $stems = [];

        foreach ($tokens as $token) {
            if (preg_match('/^\d+$/u', $token) === 1) {
                continue;
            }

            if (mb_strlen($token) < 3) {
                continue;
            }

            if (in_array($token, self::STOPWORDS, true)) {
                continue;
            }

            $stems[] = $this->stem($token);
        }

        return array_values(array_unique($stems));
    }

    private function stem(string $word): string
    {
        $length = mb_strlen($word);

        // Грубое усечение окончаний: для сверки ключевых пунктов достаточно
        // совпадения основы, а не морфологического разбора.
        if ($length >= 6) {
            return mb_substr($word, 0, 5);
        }

        if ($length === 5) {
            return mb_substr($word, 0, 4);
        }

        return $word;
    }

    /**
     * Нормализация: нижний регистр, «ё» → «е», пунктуация → пробел.
     */
    private function normalize(string $text): string
    {
        $text = mb_strtolower($text, 'UTF-8');
        $text = str_replace('ё', 'е', $text);
        $text = preg_replace('/[^\p{L}\p{N}]+/u', ' ', $text) ?? $text;

        return trim(preg_replace('/\s+/u', ' ', $text) ?? $text);
    }

    /**
     * Утилита для внешних вызовов: разбор пунктов банка в снимок.
     *
     * @param  iterable<int, QuestionPoint>  $points
     * @return list<array{position:int,text:string,quote:?string,weight:float}>
     */
    public static function snapshotPoints(iterable $points): array
    {
        $snapshot = [];

        foreach ($points as $point) {
            $snapshot[] = [
                'position' => (int) $point->position,
                'text' => (string) $point->text,
                'quote' => $point->quote !== null ? (string) $point->quote : null,
                'weight' => (float) $point->weight,
            ];
        }

        return $snapshot;
    }
}

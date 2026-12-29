<?php

namespace App\Services;

use App\Exceptions\ExamFlowException;
use App\Models\Assessment;
use App\Models\GenerationJob;
use App\Models\Question;
use App\Models\Subject;
use App\Models\User;
use Illuminate\Database\Eloquent\Relations\HasMany;
use Illuminate\Http\Client\ConnectionException;
use Illuminate\Http\Client\RequestException;
use Illuminate\Support\Collection;
use Illuminate\Support\Facades\DB;
use Throwable;
use UnexpectedValueException;

/**
 * Генерация вопросов по материалу предмета через ai-agent.
 * Работает и на старте попытки (снимок), и в админке (запись в банк).
 */
class QuestionGenerationService
{
    public const PROMPT_CODE = 'question_generation';

    /** Меньше двух ключевых пунктов — вопрос негодный. */
    private const MIN_POINTS = 2;

    public function __construct(private AiAgentClient $aiAgent) {}

    /**
     * Генерирует вопросы по материалу, не записывая их в банк.
     *
     * @return list<array{text:string, points:list<array{position:int,text:string,quote:?string,weight:float}>,
     *                    maxScore:float, model:?string, promptCode:string}>
     */
    public function generateFromMaterial(
        Subject $subject,
        int $count,
        ?Assessment $assessment = null
    ): array {
        $count = max(1, $count);

        $chunks = $this->chunksQuery($subject, $assessment)
            ->get();

        if ($chunks->isEmpty()) {
            throw ExamFlowException::noQuestions(
                'В материале предмета нет подходящих фрагментов для генерации вопросов.'
            );
        }

        $generated = [];
        $existing = [];
        $aiFailures = 0;

        foreach ($chunks as $chunk) {
            if (count($generated) >= $count) {
                break;
            }

            $chunkText = trim((string) $chunk->text);

            if ($chunkText === '') {
                continue;
            }

            try {
                $response = $this->aiAgent->generateQuestion([
                    'chunk' => $chunkText,
                    'existing' => $existing,
                ]);
            } catch (ConnectionException|RequestException|UnexpectedValueException) {
                $aiFailures++;

                continue;
            } catch (Throwable) {
                $aiFailures++;

                continue;
            }

            $blueprint = $this->blueprintFromResponse($response);

            if ($blueprint === null) {
                continue;
            }

            $generated[] = $blueprint;
            $existing[] = $blueprint['text'];
        }

        if ($generated === []) {
            if ($aiFailures > 0) {
                throw ExamFlowException::aiUnavailable();
            }

            throw ExamFlowException::noQuestions(
                'Не удалось подготовить вопросы по материалу предмета.'
            );
        }

        return $generated;
    }

    /**
     * Фоновая генерация: прогресс пишем в job, вопросы создаём по ходу.
     */
    public function runJob(GenerationJob $job): void
    {
        $job->forceFill([
            'status' => GenerationJob::STATUS_RUNNING,
            'error' => null,
        ])->save();

        $subject = Subject::findOrFail($job->subject_id);
        $assessment = $job->assessment_id !== null
            ? Assessment::query()->whereKey($job->assessment_id)->first()
            : null;
        $assessment ??= $subject->defaultAssessment;

        $chunks = $this->chunksQuery($subject, $assessment)
            ->pluck('text')
            ->map(static fn ($value): string => trim((string) $value))
            ->filter(static fn (string $value): bool => $value !== '')
            ->values()
            ->all();

        if ($chunks === []) {
            throw ExamFlowException::noQuestions(
                'В материале предмета нет подходящих фрагментов для генерации вопросов.'
            );
        }

        $target = max(1, (int) $job->requested);
        // Берём с запасом: часть случайных фрагментов может не дать вопроса.
        $candidateCount = min(count($chunks), max($target * 2, $target + 2));
        $quotas = $this->planQuotas($chunks, $candidateCount);

        // Уже существующие вопросы банка: модель просят не повторяться.
        $existing = Question::query()
            ->where('subject_id', $subject->id)
            ->whereNull('deleted_at')
            ->when(
                $assessment !== null,
                fn ($query) => $query->where(function ($inner) use ($assessment): void {
                    $inner->where('assessment_id', $assessment->id);

                    if ($assessment->is_default) {
                        $inner->orWhereNull('assessment_id');
                    }
                })
            )
            ->orderByDesc('id')
            ->limit(40)
            ->pluck('text')
            ->map(static fn ($value): string => (string) $value)
            ->filter()
            ->values()
            ->all();

        $items = [];

        foreach ($quotas as $index => $count) {
            if ($count > 0) {
                $items[] = [
                    'chunk' => $chunks[$index],
                    'count' => $count,
                    'existing' => $existing,
                ];
            }
        }

        if ($items === []) {
            throw ExamFlowException::noQuestions(
                'Не удалось подготовить вопросы по материалу предмета.'
            );
        }

        $created = 0;
        $duplicates = 0;
        $errors = [];

        /*
         * Отправляем фрагменты группами и сохраняем вопросы после каждой:
         * если группа упадёт, уже созданное останется в банке. Если вопросов
         * не хватает, добираем следующие фрагменты до лимита времени.
         */
        $groupSize = max(1, (int) config('services.ai_agent.workers', 4));
        $maxChunks = min(
            count($chunks),
            max((int) $job->requested * 2, $groupSize + 2)
        );
        $budget = max(0, (int) config('services.ai_agent.job_budget_seconds', 900));
        $startedAt = microtime(true);

        // Запас: по одному вопросу с фрагментов вне плана квот.
        $reserve = [];

        foreach ($chunks as $index => $text) {
            if (($quotas[$index] ?? 0) === 0) {
                $reserve[] = [
                    'chunk' => $text,
                    'count' => 1,
                    'existing' => $existing,
                ];
            }
        }

        $sent = count($items);
        $queue = array_values($items);

        while ($queue !== []) {
            $group = array_splice($queue, 0, $groupSize);

            $job->refresh();

            // Отмену ловим между группами, созданное оставляем.
            if ($job->status === GenerationJob::STATUS_CANCELLED) {
                return;
            }

            try {
                $response = $this->aiAgent->generateBatch(array_values($group));
                $results = $response['data']['results'] ?? null;

                if (! is_array($results) || $results === []) {
                    $errors[] = 'ИИ-сервис не вернул результаты генерации.';

                    continue;
                }
            } catch (Throwable $exception) {
                $errors[] = mb_substr($exception->getMessage(), 0, 300);

                continue;
            }

            $model = isset($response['data']['model']) && is_string($response['data']['model'])
                ? $response['data']['model']
                : null;

            foreach (array_values($group) as $index => $item) {
                $result = $results[$index] ?? null;

                if (! is_array($result)) {
                    continue;
                }

                if (($result['error'] ?? null) !== null) {
                    $errors[] = (string) $result['error'];

                    continue;
                }

                foreach (($result['questions'] ?? []) as $raw) {
                    if (! is_array($raw)) {
                        continue;
                    }

                    $blueprint = $this->blueprintFromBatch($raw, $item['chunk'], $model);

                    if ($blueprint === null) {
                        continue;
                    }

                    if ($this->saveBlueprint($subject, $blueprint, $job->user_id, $assessment) === null) {
                        $duplicates++;

                        continue; // такой вопрос уже есть в банке
                    }

                    $created++;

                    if ($created >= $target) {
                        break 2;
                    }

                    $job->forceFill([
                        'created_count' => $created,
                        'skipped_count' => $duplicates,
                    ])->save();
                }
            }

            // Вопросов не хватает — берём следующие фрагменты.
            if ($created >= (int) $job->requested) {
                break;
            }

            if ($budget > 0 && microtime(true) - $startedAt > $budget) {
                break;
            }

            while ($queue === [] && $reserve !== [] && $sent < $maxChunks) {
                $queue[] = array_shift($reserve);
                $sent++;
            }
        }

        $job->refresh();

        // Отменили во время работы группы: статус не трогаем.
        if ($job->status === GenerationJob::STATUS_CANCELLED) {
            return;
        }

        if ($created === 0) {
            $job->forceFill([
                'status' => $duplicates > 0
                    ? GenerationJob::STATUS_DONE
                    : GenerationJob::STATUS_FAILED,
                'created_count' => 0,
                'skipped_count' => $duplicates,
                'error' => $duplicates > 0
                    ? 'Модель предложила только вопросы, которые уже есть в банке.'
                    : ($errors[0] ?? 'Модель не вернула ни одного корректного вопроса. Попробуйте ещё раз.'),
            ])->save();

            return;
        }

        $job->forceFill([
            'status' => GenerationJob::STATUS_DONE,
            'created_count' => $created,
            'skipped_count' => $duplicates,
            'error' => $errors === []
                ? null
                : 'Часть вопросов не создана: '.mb_substr((string) $errors[0], 0, 300),
        ])->save();
    }

    /**
     * Фрагменты материала теста. Для теста по умолчанию берём и фрагменты
     * без привязки.
     *
     * @return HasMany
     */
    private function chunksQuery(Subject $subject, ?Assessment $assessment)
    {
        return $subject->materialChunks()
            ->where('eligible', true)
            ->when(
                $assessment !== null,
                fn ($query) => $query->where(function ($inner) use ($assessment): void {
                    $inner->where('assessment_id', $assessment->id);

                    if ($assessment->is_default) {
                        $inner->orWhereNull('assessment_id');
                    }
                })
            )
            // Берём разные фрагменты, а не только первые служебные страницы PDF.
            ->reorder()->inRandomOrder();
    }

    /**
     * Сколько вопросов просить у каждого фрагмента: по кругу, пока не упрёмся
     * в лимит на фрагмент.
     *
     * @param  list<string>  $chunks
     * @return array<int, int>
     */
    private function planQuotas(array $chunks, int $requested): array
    {
        $perChunk = max(1, (int) config('services.ai_agent.questions_per_chunk', 3));

        $caps = [];

        foreach ($chunks as $index => $text) {
            // Ограничиваем только числом вопросов на фрагмент.
            $caps[$index] = $perChunk;
        }

        $quota = array_fill(0, count($chunks), 0);
        $left = max(1, $requested);

        while ($left > 0) {
            $progress = false;

            foreach ($chunks as $index => $_) {
                if ($left <= 0) {
                    break;
                }

                if ($quota[$index] < $caps[$index]) {
                    $quota[$index]++;
                    $left--;
                    $progress = true;
                }
            }

            if (! $progress) {
                break;
            }
        }

        return $quota;
    }

    /**
     * Собирает вопрос из ответа батча, отбрасывая негодные пункты.
     *
     * @return array{text:string, points:list<array{position:int,text:string,quote:?string,weight:float}>,
     *               maxScore:float, model:?string, promptCode:string}|null
     */
    private function blueprintFromBatch(array $question, string $chunk, ?string $model): ?array
    {
        $text = trim((string) ($question['question'] ?? ''));
        $rawPoints = $question['points'] ?? null;

        if ($text === '' || ! is_array($rawPoints)) {
            return null;
        }

        $points = [];

        foreach (array_values($rawPoints) as $index => $point) {
            if (! is_array($point)) {
                continue;
            }

            $pointText = trim((string) ($point['text'] ?? ''));
            $quote = trim((string) ($point['quote'] ?? ''));

            if ($pointText === '' || $quote === '') {
                continue;
            }

            if (! $this->quotePresent($chunk, $quote)) {
                continue;
            }

            $points[] = [
                'position' => count($points) + 1,
                'text' => $pointText,
                'quote' => $quote,
                'weight' => 1.0,
            ];
        }

        if (count($points) < self::MIN_POINTS) {
            return null;
        }

        return [
            'text' => $text,
            'points' => $points,
            'maxScore' => 1.0,
            'model' => $model,
            'promptCode' => self::PROMPT_CODE,
        ];
    }

    // Проверяет, что цитата реально есть в тексте фрагмента.
    private function quotePresent(string $source, string $quote): bool
    {
        $normalize = static function (string $value): string {
            $value = mb_strtolower(str_replace('ё', 'е', $value));
            $value = preg_replace('/[«»""“”]/u', '"', $value) ?? $value;
            $value = preg_replace('/\s+/u', ' ', $value) ?? $value;

            return trim($value, " \t\n\r\0\x0B.,;:!?\"'");
        };

        $normalizedQuote = $normalize($quote);

        return mb_strlen($normalizedQuote) >= 12
            && str_contains($normalize($source), $normalizedQuote);
    }

    // Сохраняет вопрос в банк, если такого там ещё нет.
    private function saveBlueprint(
        Subject $subject,
        array $blueprint,
        ?int $actorId,
        ?Assessment $assessment = null
    ): ?Question {
        $duplicate = Question::query()
            ->where('subject_id', $subject->id)
            ->whereNull('deleted_at')
            ->when(
                $assessment !== null,
                fn ($query) => $query->where(function ($inner) use ($assessment): void {
                    $inner->where('assessment_id', $assessment->id);

                    if ($assessment->is_default) {
                        $inner->orWhereNull('assessment_id');
                    }
                })
            )
            ->whereRaw('lower(text) = ?', [mb_strtolower($blueprint['text'])])
            ->exists();

        if ($duplicate) {
            return null;
        }

        $question = Question::create([
            'subject_id' => $subject->id,
            'assessment_id' => $assessment?->id,
            'text' => $blueprint['text'],
            'type' => 'open',
            'max_score' => $blueprint['maxScore'],
            'explanation' => null,
            'is_generated' => true,
            'generation_model_code' => $blueprint['model'],
            'prompt_code' => $blueprint['promptCode'],
            'status' => 'active',
            'version' => 1,
            'created_by' => $actorId,
        ]);

        foreach ($blueprint['points'] as $point) {
            $question->points()->create([
                'position' => $point['position'],
                'text' => $point['text'],
                'quote' => $point['quote'],
                'weight' => $point['weight'],
            ]);
        }

        return $question->load('points');
    }

    /**
     * Генерирует вопросы и сохраняет их в банк.
     *
     * @return Collection<int, Question>
     */
    public function generateAndSave(
        Subject $subject,
        int $count,
        ?User $actor = null,
        ?Assessment $assessment = null
    ): Collection {
        $blueprints = $this->generateFromMaterial($subject, $count, $assessment);

        return DB::transaction(function () use ($subject, $blueprints, $actor, $assessment): Collection {
            return collect($blueprints)->map(function (array $blueprint) use ($subject, $actor, $assessment): Question {
                $question = Question::create([
                    'subject_id' => $subject->id,
                    'assessment_id' => $assessment?->id,
                    'text' => $blueprint['text'],
                    'type' => 'open',
                    'max_score' => $blueprint['maxScore'],
                    'explanation' => null,
                    'is_generated' => true,
                    'generation_model_code' => $blueprint['model'],
                    'prompt_code' => $blueprint['promptCode'],
                    'status' => 'active',
                    'version' => 1,
                    'created_by' => $actor?->id,
                ]);

                foreach ($blueprint['points'] as $point) {
                    $question->points()->create([
                        'position' => $point['position'],
                        'text' => $point['text'],
                        'quote' => $point['quote'],
                        'weight' => $point['weight'],
                    ]);
                }

                return $question->load('points');
            });
        });
    }

    /**
     * Собирает вопрос из ответа одиночной генерации.
     *
     * @return array{text:string, points:list<array{position:int,text:string,quote:?string,weight:float}>,
     *               maxScore:float, model:?string, promptCode:string}|null
     */
    private function blueprintFromResponse(array $response): ?array
    {
        if (($response['data']['status'] ?? null) !== 'generated') {
            return null;
        }

        $question = $response['data']['question'] ?? null;

        if (! is_array($question)) {
            return null;
        }

        $text = trim((string) ($question['question'] ?? ''));
        $rawPoints = $question['points'] ?? null;

        if ($text === '' || ! is_array($rawPoints)) {
            return null;
        }

        $points = [];

        foreach (array_values($rawPoints) as $index => $point) {
            if (! is_array($point)) {
                continue;
            }

            $pointText = trim((string) ($point['text'] ?? ''));

            if ($pointText === '') {
                continue;
            }

            $points[] = [
                'position' => $index + 1,
                'text' => $pointText,
                'quote' => isset($point['quote']) && $point['quote'] !== ''
                    ? (string) $point['quote']
                    : null,
                'weight' => 1.0,
            ];
        }

        if (count($points) < self::MIN_POINTS) {
            return null;
        }

        return [
            'text' => $text,
            'points' => $points,
            'maxScore' => 1.0,
            'model' => isset($response['data']['model']) && is_string($response['data']['model'])
                ? $response['data']['model']
                : null,
            'promptCode' => self::PROMPT_CODE,
        ];
    }
}

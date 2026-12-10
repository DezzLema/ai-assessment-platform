<?php

namespace App\Services;

use App\Exceptions\ExamFlowException;
use App\Models\Question;
use App\Models\Subject;
use App\Models\User;
use Illuminate\Http\Client\ConnectionException;
use Illuminate\Http\Client\RequestException;
use Illuminate\Support\Collection;
use Illuminate\Support\Facades\DB;
use Throwable;
use UnexpectedValueException;

/**
 * Генерация вопросов по нарезанному материалу предмета через ai-agent
 * (docs/exam-flow.md §3, §5.3).
 *
 * Используется в двух местах: старт попытки при пустом банке (снимок без
 * записи в банк) и админский endpoint генерации (с записью в банк).
 */
class QuestionGenerationService
{
    public const PROMPT_CODE = 'question_generation';

    /** Минимальное число ключевых пунктов, иначе вопрос считается негодным. */
    private const MIN_POINTS = 2;

    public function __construct(private AiAgentClient $aiAgent) {}

    /**
     * Сгенерировать вопросы по материалу, не записывая их в банк.
     *
     * @return list<array{text:string, points:list<array{position:int,text:string,quote:?string,weight:float}>,
     *                    maxScore:float, model:?string, promptCode:string}>
     */
    public function generateFromMaterial(Subject $subject, int $count): array
    {
        $count = max(1, $count);

        $chunks = $subject->materialChunks()
            ->where('eligible', true)
            ->orderBy('chunk_index')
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
     * Сгенерировать вопросы и сохранить их в банк предмета.
     *
     * @return Collection<int, Question>
     */
    public function generateAndSave(Subject $subject, int $count, ?User $actor = null): Collection
    {
        $blueprints = $this->generateFromMaterial($subject, $count);

        return DB::transaction(function () use ($subject, $blueprints, $actor): Collection {
            return collect($blueprints)->map(function (array $blueprint) use ($subject, $actor): Question {
                $question = Question::create([
                    'subject_id' => $subject->id,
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

<?php

namespace App\Services;

use Illuminate\Http\Client\PendingRequest;
use Illuminate\Support\Facades\Http;
use Throwable;
use UnexpectedValueException;

/**
 * HTTP-клиент внутреннего ИИ-сервиса (`ai-agent`).
 *
 * К запросам генерации и проверки добавляются выбранная в админке модель
 * (`ai_models.model_key`) и активный промпт (`prompt_versions`). Если
 * настройки ещё не заведены (или БД недоступна), ai-agent использует
 * значения по умолчанию из окружения.
 */
class AiAgentClient
{
    public function __construct(private ?AiConfigService $aiConfig = null)
    {
        $this->aiConfig ??= app(AiConfigService::class);
    }

    public function health(): array
    {
        $response = Http::timeout(10)
            ->get($this->baseUrl().'/health')
            ->throw();

        return $this->responseData($response->json());
    }

    public function prepareMaterial(string $contents, string $filename): array
    {
        $this->allowLongRun();

        $response = $this->authenticatedRequest()
            ->attach('material', $contents, $filename)
            ->post($this->baseUrl().'/materials/prepare')
            ->throw();

        return $this->responseData($response->json());
    }

    public function generateQuestion(array $payload): array
    {
        $this->allowLongRun();

        $payload = $this->withAgentOptions($payload, 'generation', 'question_generation');

        $response = $this->authenticatedRequest()
            ->post($this->baseUrl().'/questions/generate', $payload)
            ->throw();

        return $this->responseData($response->json());
    }

    /**
     * Сгенерировать вопросы для нескольких фрагментов за один вызов:
     * ai-agent выполняет их параллельно (config.WORKERS).
     *
     * @param  list<array{chunk:string, count:int, existing?:list<string>}>  $items
     * @return array<string, mixed>
     */
    public function generateBatch(array $items): array
    {
        $this->allowLongRun();

        $payload = $this->withAgentOptions(
            ['items' => $items],
            'generation',
            'question_generation'
        );

        $response = $this->authenticatedRequest()
            ->post($this->baseUrl().'/questions/batch_generate', $payload)
            ->throw();

        return $this->responseData($response->json());
    }

    public function gradeAnswer(array $payload): array
    {
        $this->allowLongRun();

        $points = $payload['question']['points'] ?? null;
        $promptCode = is_array($points) && $points !== []
            ? 'answer_evaluation'
            : 'answer_evaluation_free';

        $payload = $this->withAgentOptions($payload, 'evaluation', $promptCode);

        $response = $this->authenticatedRequest()
            ->post($this->baseUrl().'/answers/grade', $payload)
            ->throw();

        return $this->responseData($response->json());
    }

    /**
     * Дополнить payload модели и промптом из настроек админки.
     *
     * @param  array<string, mixed>  $payload
     * @return array<string, mixed>
     */
    private function withAgentOptions(array $payload, string $purpose, string $promptCode): array
    {
        try {
            $options = $this->aiConfig?->agentOptions($purpose, $promptCode) ?? [];
        } catch (Throwable) {
            // Настройки ИИ ещё не созданы (или БД недоступна в юнит-тестах):
            // не мешаем вызову, ai-agent применит значения по умолчанию.
            $options = [];
        }

        foreach ($options as $key => $value) {
            if ($value !== null && $value !== '') {
                $payload[$key] = $value;
            }
        }

        return $payload;
    }

    private function authenticatedRequest(): PendingRequest
    {
        $request = Http::timeout(
            (int) config('services.ai_agent.timeout', 1800)
        )->connectTimeout(10)->acceptJson();

        $token = (string) config('services.ai_agent.token', '');

        if ($token !== '') {
            $request = $request->withHeaders([
                'X-Internal-Token' => $token,
            ]);
        }

        // Ключ облачной модели задаётся в админке и передаётся ai-agent
        // только на время запроса; в логи и ответы он не попадает.
        try {
            $apiKey = $this->aiConfig?->apiKey();
        } catch (Throwable) {
            $apiKey = null;
        }

        if (is_string($apiKey) && $apiKey !== '') {
            $request = $request->withHeaders([
                'X-LLM-Api-Key' => $apiKey,
            ]);
        }

        return $request;
    }

    /**
     * Облачная модель отвечает десятки секунд, а на слабом канале — минуты.
     * Стандартный лимит PHP (30 с) обрывал бы генерацию вопросов.
     */
    private function allowLongRun(): void
    {
        if (function_exists('set_time_limit')) {
            @set_time_limit(0);
        }
    }

    private function baseUrl(): string
    {
        return rtrim(
            (string) config('services.ai_agent.base_url', 'http://ai-agent:8100'),
            '/'
        );
    }

    private function responseData(mixed $data): array
    {
        if (! is_array($data)) {
            throw new UnexpectedValueException(
                'ИИ-сервис вернул ответ в неизвестном формате.'
            );
        }

        return $data;
    }
}

<?php

namespace App\Services;

use Illuminate\Http\Client\PendingRequest;
use Illuminate\Support\Facades\Http;
use Throwable;
use UnexpectedValueException;

/**
 * HTTP-клиент внутреннего ИИ-сервиса (ai-agent).
 */
class AiAgentClient
{
    public function __construct(private ?AiConfigService $aiConfig = null)
    {
        $this->aiConfig ??= app(AiConfigService::class);
    }

    // Проверка, что сервис жив.
    public function health(): array
    {
        $response = Http::timeout(10)
            ->get($this->baseUrl().'/health')
            ->throw();

        return $this->responseData($response->json());
    }

    // Отдаёт файл на разбор и получает кусочки текста.
    public function prepareMaterial(string $contents, string $filename): array
    {
        $this->allowLongRun();

        $response = $this->authenticatedRequest()
            ->attach('material', $contents, $filename)
            ->post($this->baseUrl().'/materials/prepare')
            ->throw();

        return $this->responseData($response->json());
    }

    // Генерирует один вопрос по фрагменту материала.
    public function generateQuestion(array $payload): array
    {
        $this->allowLongRun();

        $payload = $this->withAgentOptions($payload, 'generation');

        $response = $this->authenticatedRequest()
            ->post($this->baseUrl().'/questions/generate', $payload)
            ->throw();

        return $this->responseData($response->json());
    }

    /**
     * Генерирует вопросы сразу для нескольких фрагментов.
     *
     * @param  list<array{chunk:string, count:int, existing?:list<string>}>  $items
     * @return array<string, mixed>
     */
    public function generateBatch(array $items): array
    {
        $this->allowLongRun();

        $payload = $this->withAgentOptions(['items' => $items], 'generation');

        $response = $this->authenticatedRequest()
            ->post($this->baseUrl().'/questions/batch_generate', $payload)
            ->throw();

        return $this->responseData($response->json());
    }

    // Проверяет ответ студента.
    public function gradeAnswer(array $payload): array
    {
        $this->allowLongRun();

        $payload = $this->withAgentOptions($payload, 'evaluation');

        $response = $this->authenticatedRequest()
            ->post($this->baseUrl().'/answers/grade', $payload)
            ->throw();

        return $this->responseData($response->json());
    }

    /**
     * Дополняет запрос моделью из настроек админки.
     *
     * @param  array<string, mixed>  $payload
     * @return array<string, mixed>
     */
    private function withAgentOptions(array $payload, string $purpose): array
    {
        try {
            $options = $this->aiConfig?->agentOptions($purpose) ?? [];
        } catch (Throwable) {
            // Настроек ещё нет или БД недоступна: ai-agent возьмёт значения
            // по умолчанию.
            $options = [];
        }

        foreach ($options as $key => $value) {
            if ($value !== null && $value !== '') {
                $payload[$key] = $value;
            }
        }

        return $payload;
    }

    // Запрос к ai-agent с внутренним токеном и длинным таймаутом.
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

        // Ключ модели ai-agent берёт из своего окружения, через backend
        // он не передаётся и в логи не попадает.
        return $request;
    }

    /**
     * Снимает лимит времени PHP: модель отвечает десятки секунд.
     */
    private function allowLongRun(): void
    {
        if (function_exists('set_time_limit')) {
            @set_time_limit(0);
        }
    }

    // Адрес ИИ-сервиса без хвостового слэша.
    private function baseUrl(): string
    {
        return rtrim(
            (string) config('services.ai_agent.base_url', 'http://ai-agent:8100'),
            '/'
        );
    }

    // Проверяет, что сервис вернул массив.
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

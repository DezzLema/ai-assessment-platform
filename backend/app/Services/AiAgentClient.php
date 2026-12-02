<?php

namespace App\Services;

use Illuminate\Http\Client\PendingRequest;
use Illuminate\Support\Facades\Http;
use UnexpectedValueException;

class AiAgentClient
{
    public function health(): array
    {
        $response = Http::timeout(10)
            ->get($this->baseUrl().'/health')
            ->throw();

        return $this->responseData($response->json());
    }

    public function prepareMaterial(string $contents, string $filename): array
    {
        $response = $this->authenticatedRequest()
            ->attach('material', $contents, $filename)
            ->post($this->baseUrl().'/materials/prepare')
            ->throw();

        return $this->responseData($response->json());
    }

    public function generateQuestion(array $payload): array
    {
        $response = $this->authenticatedRequest()
            ->post($this->baseUrl().'/questions/generate', $payload)
            ->throw();

        return $this->responseData($response->json());
    }

    public function gradeAnswer(array $payload): array
    {
        $response = $this->authenticatedRequest()
            ->post($this->baseUrl().'/answers/grade', $payload)
            ->throw();

        return $this->responseData($response->json());
    }

    private function authenticatedRequest(): PendingRequest
    {
        $request = Http::timeout(
            (int) config('services.ai_agent.timeout', 1800)
        )->acceptJson();

        $token = (string) config('services.ai_agent.token', '');

        if ($token !== '') {
            $request = $request->withHeaders([
                'X-Internal-Token' => $token,
            ]);
        }

        return $request;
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
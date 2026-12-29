<?php

namespace Tests\Unit;

use App\Services\AiAgentClient;
use Illuminate\Http\Client\Request;
use Illuminate\Support\Facades\Http;
use Tests\TestCase;

class AiAgentClientTest extends TestCase
{
    // Адрес и токен ai-agent для всех тестов
    protected function setUp(): void
    {
        parent::setUp();

        config([
            'services.ai_agent.base_url' => 'http://ai-agent:8100',
            'services.ai_agent.token' => 'test-internal-token',
            'services.ai_agent.timeout' => 30,
        ]);
    }

    // Проверка живости идёт в /health
    public function test_health_uses_agent_health_endpoint(): void
    {
        Http::fake([
            'http://ai-agent:8100/health' => Http::response([
                'status' => 'ok',
                'service' => 'ai-assessment-agent',
                'model' => 'qwen3.5:4b',
            ]),
        ]);

        $result = app(AiAgentClient::class)->health();

        $this->assertSame('ok', $result['status']);
        $this->assertSame('qwen3.5:4b', $result['model']);

        Http::assertSent(
            fn (Request $request): bool =>
                $request->method() === 'GET'
                && $request->url() === 'http://ai-agent:8100/health'
        );
    }

    // Нарезка материала уходит multipart-запросом с токеном
    public function test_material_preparation_sends_authenticated_multipart_request(): void
    {
        Http::fake([
            'http://ai-agent:8100/materials/prepare' => Http::response([
                'data' => [
                    'summary' => [
                        'chunks_count' => 1,
                    ],
                    'chunks' => [
                        [
                            'index' => 0,
                            'text' => 'Учебный фрагмент.',
                            'eligible' => true,
                            'skip_reason' => null,
                        ],
                    ],
                ],
            ]),
        ]);

        $result = app(AiAgentClient::class)->prepareMaterial(
            'Учебный материал для теста.',
            'material.txt'
        );

        $this->assertSame(1, $result['data']['summary']['chunks_count']);
        $this->assertCount(1, $result['data']['chunks']);

        Http::assertSent(
            fn (Request $request): bool =>
                $request->method() === 'POST'
                && $request->url() === 'http://ai-agent:8100/materials/prepare'
                && $request->hasHeader('X-Internal-Token', 'test-internal-token')
        );
    }

    // Генерация вопроса передаёт фрагмент и внутренний токен
    public function test_question_generation_sends_payload_and_internal_token(): void
    {
        Http::fake([
            'http://ai-agent:8100/questions/generate' => Http::response([
                'data' => [
                    'status' => 'generated',
                    'question' => [
                        'question' => 'Что происходит?',
                        'points' => [],
                    ],
                ],
            ]),
        ]);

        $result = app(AiAgentClient::class)->generateQuestion([
            'chunk' => 'Учебный фрагмент.',
            'existing' => [],
        ]);

        $this->assertSame('generated', $result['data']['status']);

        Http::assertSent(
            fn (Request $request): bool =>
                $request->method() === 'POST'
                && $request->url() === 'http://ai-agent:8100/questions/generate'
                && $request->hasHeader('X-Internal-Token', 'test-internal-token')
                && $request->data()['chunk'] === 'Учебный фрагмент.'
        );
    }

    // Проверка ответа передаёт вопрос, ответ и токен
    public function test_answer_grading_sends_payload_and_internal_token(): void
    {
        Http::fake([
            'http://ai-agent:8100/answers/grade' => Http::response([
                'data' => [
                    'score' => 1.0,
                    'points' => [],
                    'comment' => 'Верно.',
                    'outside_material' => false,
                    'needs_review' => false,
                    'reasons' => [],
                ],
            ]),
        ]);

        $payload = [
            'question' => [
                'question' => 'Что происходит?',
                'points' => [],
            ],
            'answer' => 'Ответ студента.',
        ];

        $result = app(AiAgentClient::class)->gradeAnswer($payload);

        $this->assertEquals(1.0, $result['data']['score']);

        Http::assertSent(
            fn (Request $request): bool =>
                $request->method() === 'POST'
                && $request->url() === 'http://ai-agent:8100/answers/grade'
                && $request->hasHeader('X-Internal-Token', 'test-internal-token')
                && $request->data()['answer'] === 'Ответ студента.'
        );
    }
}
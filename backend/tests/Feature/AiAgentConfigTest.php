<?php

namespace Tests\Feature;

use App\Models\AiModel;
use App\Models\AiModelSetting;
use App\Models\PromptTemplate;
use App\Models\PromptVersion;
use App\Services\AiAgentClient;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Http\Client\Request;
use Illuminate\Support\Facades\Http;
use Tests\TestCase;

/**
 * Выбранная в админке модель и активный промпт должны доезжать до ai-agent
 * (docs/exam-flow.md §6: «Модель ИИ и промпты»).
 */
class AiAgentConfigTest extends TestCase
{
    use RefreshDatabase;

    public function test_generation_forwards_model_and_active_prompt(): void
    {
        $this->configureModel('generation', 'qwen-test');
        $this->configurePrompt('question_generation', 'Сгенерируй вопрос на языке {language}.', 3);

        Http::fake([
            'http://ai-agent:8100/questions/generate' => Http::response([
                'data' => [
                    'status' => 'generated',
                    'model' => 'qwen-test',
                    'question' => ['question' => 'Вопрос?', 'points' => []],
                ],
            ]),
        ]);

        config([
            'services.ai_agent.base_url' => 'http://ai-agent:8100',
            'services.ai_agent.token' => 'test-token',
        ]);

        app(AiAgentClient::class)->generateQuestion([
            'chunk' => 'Учебный фрагмент.',
            'existing' => [],
        ]);

        Http::assertSent(function (Request $request): bool {
            $data = $request->data();

            return $request->url() === 'http://ai-agent:8100/questions/generate'
                && ($data['model'] ?? null) === 'qwen-test'
                && ($data['prompt'] ?? null) === 'Сгенерируй вопрос на языке {language}.'
                && ($data['prompt_version'] ?? null) === 3
                && ($data['chunk'] ?? null) === 'Учебный фрагмент.';
        });
    }

    public function test_grading_uses_free_prompt_without_points_and_regular_with_points(): void
    {
        $this->configureModel('evaluation', 'judge-test');
        $this->configurePrompt('answer_evaluation', 'Оцени по пунктам {language}.', 1);
        $this->configurePrompt('answer_evaluation_free', 'Оцени свободно {language}.', 2);

        Http::fake([
            'http://ai-agent:8100/answers/grade' => Http::response([
                'data' => [
                    'score' => 0.5,
                    'points' => [],
                    'comment' => 'Ок.',
                    'outside_material' => false,
                    'needs_review' => false,
                    'reasons' => [],
                ],
            ]),
        ]);

        config([
            'services.ai_agent.base_url' => 'http://ai-agent:8100',
            'services.ai_agent.token' => 'test-token',
        ]);

        $client = app(AiAgentClient::class);

        $client->gradeAnswer([
            'question' => ['question' => 'Вопрос?', 'points' => []],
            'answer' => 'Ответ.',
        ]);

        Http::assertSent(fn (Request $request): bool => ($request->data()['prompt'] ?? null)
            === 'Оцени свободно {language}.');

        $client->gradeAnswer([
            'question' => [
                'question' => 'Вопрос?',
                'points' => [['id' => 1, 'text' => 'Пункт', 'quote' => 'цитата']],
            ],
            'answer' => 'Ответ.',
        ]);

        Http::assertSent(fn (Request $request): bool => ($request->data()['prompt'] ?? null)
            === 'Оцени по пунктам {language}.');
    }

    private function configureModel(string $purpose, string $modelKey): void
    {
        $code = $purpose.'-test-model';

        AiModel::create([
            'code' => $code,
            'provider' => 'internal',
            'model_key' => $modelKey,
            'display_name' => $modelKey,
            'capabilities' => [$purpose => true],
            'default_parameters' => [],
            'is_active' => true,
        ]);

        AiModelSetting::create([
            'purpose' => $purpose,
            'model_code' => $code,
            'parameters' => [],
            'is_active' => true,
        ]);
    }

    private function configurePrompt(string $code, string $body, int $version): void
    {
        $template = PromptTemplate::create([
            'code' => $code,
            'purpose' => $code === 'question_generation' ? 'generation' : 'evaluation',
            'title' => $code,
            'is_active' => true,
        ]);

        PromptVersion::create([
            'prompt_template_id' => $template->id,
            'version' => $version,
            'body' => $body,
            'variables' => ['language'],
            'is_active' => true,
        ]);
    }
}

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

// Выбранная в админке модель должна доезжать до ai-agent, а промпты из БД
// больше не передаются: их задаёт сам ai-agent.
class AiAgentConfigTest extends TestCase
{
    use RefreshDatabase;

    // Генерация отправляет модель и не отправляет промпт
    public function test_generation_forwards_model_without_prompt(): void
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
                && ! array_key_exists('prompt', $data)
                && ! array_key_exists('prompt_version', $data)
                && ($data['chunk'] ?? null) === 'Учебный фрагмент.';
        });
    }

    // Проверка ответа тоже передаёт модель без промпта, при обоих видах пунктов
    public function test_grading_forwards_model_without_prompt_for_both_point_shapes(): void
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

        $client->gradeAnswer([
            'question' => [
                'question' => 'Вопрос?',
                'points' => [['id' => 1, 'text' => 'Пункт', 'quote' => 'цитата']],
            ],
            'answer' => 'Ответ.',
        ]);

        $recorded = Http::recorded();
        $this->assertCount(2, $recorded);

        foreach ($recorded as [$request]) {
            $data = $request->data();
            $this->assertSame('judge-test', $data['model'] ?? null);
            $this->assertArrayNotHasKey('prompt', $data);
            $this->assertArrayNotHasKey('prompt_version', $data);
        }

        $this->assertSame([], $recorded[0][0]->data()['question']['points']);
        $this->assertCount(1, $recorded[1][0]->data()['question']['points']);
    }

    // Создаёт модель и делает её активной для указанного назначения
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

    // Создаёт или обновляет версию промпта. В тестовой БД могут остаться
    // сидовые промпты, поэтому версию перезаписываем явно.
    private function configurePrompt(string $code, string $body, int $version): void
    {
        $template = PromptTemplate::firstOrCreate(
            ['code' => $code],
            [
                'purpose' => $code === 'question_generation' ? 'generation' : 'evaluation',
                'title' => $code,
                'is_active' => true,
            ]
        );

        PromptVersion::updateOrCreate(
            [
                'prompt_template_id' => $template->id,
                'version' => $version,
            ],
            [
                'body' => $body,
                'variables' => ['language'],
                'is_active' => true,
            ]
        );
    }
}

<?php

namespace Database\Seeders;

use App\Models\AiModel;
use App\Models\AiModelSetting;
use App\Models\Direction;
use App\Models\PromptTemplate;
use App\Models\PromptVersion;
use App\Models\User;
use Illuminate\Database\Seeder;
use Illuminate\Support\Facades\Hash;

class DatabaseSeeder extends Seeder
{
    /** Стандартный пароль администраторов при первом запуске. */
    private const DEFAULT_ADMIN_PASSWORD = 'Admin12345';

    /**
     * Инициализация экземпляра (docs/database-schema.md §9).
     *
     * Сид идемпотентен: повторный запуск не перезаписывает пароль
     * и отредактированные промпты.
     */
    public function run(): void
    {
        $this->seedDirections();
        $this->seedAdmin();
        $this->seedAiModels();
        $this->seedPrompts();
    }

    private function seedDirections(): void
    {
        $directions = [
            ['code' => '09.03.01', 'title' => '09.03.01 Информатика и вычислительная техника'],
            ['code' => '09.03.02', 'title' => '09.03.02 Информационные системы и технологии'],
            ['code' => '09.03.03', 'title' => '09.03.03 Прикладная информатика'],
            ['code' => '09.03.04', 'title' => '09.03.04 Программная инженерия'],
        ];

        foreach ($directions as $index => $direction) {
            Direction::updateOrCreate(
                ['code' => $direction['code']],
                [
                    'name' => $direction['title'],
                    'sort_order' => $index,
                    'is_active' => true,
                ]
            );
        }
    }

    private function seedAdmin(): void
    {
        foreach ((array) config('mobile.seed_admins', []) as $definition) {
            $email = strtolower(trim((string) ($definition['email'] ?? '')));

            if ($email === '') {
                continue;
            }

            $name = trim((string) ($definition['name'] ?? '')) ?: 'Администратор';
            $password = trim((string) ($definition['password'] ?? ''));
            $isDefaultPassword = $password === '' || $password === self::DEFAULT_ADMIN_PASSWORD;

            if ($isDefaultPassword) {
                $password = self::DEFAULT_ADMIN_PASSWORD;
            }

            $admin = User::where('email', $email)->first();

            if ($admin === null) {
                $admin = new User;
                $admin->forceFill([
                    'name' => $name,
                    'email' => $email,
                    'password' => Hash::make($password),
                    'role' => User::ROLE_ADMIN,
                    'status' => User::STATUS_ACTIVE,
                    'email_verified_at' => now(),
                    'is_protected' => true,
                ]);
                $admin->save();
                $admin->ensureExternalId();

                $this->command?->warn(
                    $isDefaultPassword
                        ? 'Создан администратор '.$email.'. Пароль по умолчанию: '
                            .self::DEFAULT_ADMIN_PASSWORD.' — смените его после первого входа.'
                        : 'Создан администратор '.$email.'. Пароль взят из окружения — '
                            .'смените его после первого входа, если он стандартный.'
                );

                continue;
            }

            if ($admin->role !== User::ROLE_ADMIN) {
                $admin->forceFill(['role' => User::ROLE_ADMIN])->save();
            }

            if ($admin->email_verified_at === null) {
                $admin->forceFill(['email_verified_at' => now()])->save();
            }
        }
    }

    private function seedAiModels(): void
    {
        /*
         * ИИ работает в облаке (OpenAI-совместимый API), локальной Ollama нет.
         * model_key — имя модели у провайдера; его же backend передаёт в
         * ai-agent при генерации вопросов и проверке ответов.
         * По умолчанию — официальный DeepSeek API (LLM_API_URL/LLM_MODEL в .env).
         */
        $modelKey = (string) env('LLM_MODEL', 'deepseek-flash');
        $provider = parse_url((string) env('LLM_API_URL', 'https://api.deepseek.com'), PHP_URL_HOST) ?: 'cloud';

        $models = [
            [
                'code' => 'cloud-generator',
                'provider' => $provider,
                'model_key' => $modelKey,
                'display_name' => 'Облако · генерация вопросов',
                'capabilities' => ['generation' => true, 'evaluation' => false],
                'default_parameters' => ['temperature' => 0.6],
            ],
            [
                'code' => 'cloud-evaluator',
                'provider' => $provider,
                'model_key' => $modelKey,
                'display_name' => 'Облако · проверка ответов',
                'capabilities' => ['generation' => false, 'evaluation' => true],
                'default_parameters' => ['temperature' => 0.2],
            ],
        ];

        foreach ($models as $model) {
            AiModel::updateOrCreate(['code' => $model['code']], $model + ['is_active' => true]);
        }

        // Настройки указывают на удалённые локальные модели — переводим на облако.
        foreach (['generation' => 'cloud-generator', 'evaluation' => 'cloud-evaluator'] as $purpose => $code) {
            $setting = AiModelSetting::where('purpose', $purpose)
                ->where('is_active', true)
                ->first();

            $valid = $setting !== null
                && AiModel::where('code', $setting->model_code)
                    ->where('is_active', true)
                    ->exists();

            if ($valid) {
                continue;
            }

            AiModelSetting::where('purpose', $purpose)->update(['is_active' => false]);

            AiModelSetting::create([
                'purpose' => $purpose,
                'model_code' => $code,
                'parameters' => [],
                'is_active' => true,
            ]);
        }

        // Локальные модели прошлой версии больше не используются.
        AiModel::where('provider', 'ollama')
            ->orWhereIn('code', ['mock-generator', 'mock-evaluator'])
            ->delete();
    }

    private function seedPrompts(): void
    {
        $prompts = [
            [
                'code' => 'question_generation',
                'purpose' => 'generation',
                'title' => 'Генерация вопросов',
                'body' => 'Сформулируй ОДИН экзаменационный вопрос по фрагменту учебного материала на языке {language}. '
                    .'Правила: ровно один вопрос и один вопросительный знак, нельзя объединять два вопроса '
                    .'союзами «и», «а также», «или»; спрашивай только по сути материала и не упоминай '
                    .'фрагмент, текст, документ, главу, раздел, рисунок или таблицу; если во фрагменте '
                    .'несколько тем, выбери только первую и не упоминай остальные; верни 2–4 ключевых пункта, '
                    .'каждый — законченное утверждение, которое прямо требуется вопросом; для каждого пункта '
                    .'приведи дословную цитату из фрагмента; ответ — только JSON по схеме.',
            ],
            [
                'code' => 'answer_evaluation',
                'purpose' => 'evaluation',
                'title' => 'Оценка ответа по ключевым пунктам',
                'body' => 'Оцени ответ студента по ключевым пунктам на языке {language}. '
                    .'Для каждого пункта укажи full/partial/none и цитату из ответа. Дай короткий комментарий.',
            ],
            [
                'code' => 'answer_evaluation_free',
                'purpose' => 'evaluation',
                'title' => 'Свободная оценка ответа',
                'body' => 'Оцени ответ студента на языке {language} по смыслу. '
                    .'Верни score от 0 до 1 и короткий комментарий.',
            ],
        ];

        // Для существующей установки промпты обновляются миграциями,
        // для чистой установки берём те же файлы, что и ai-agent.
        $promptFiles = [
            'answer_evaluation' => 'prompts/answer_evaluation.txt',
            'question_generation' => 'prompts/question_generation.txt',
        ];

        foreach ($promptFiles as $code => $relativePath) {
            $promptBody = trim((string) @file_get_contents(database_path($relativePath)));

            if ($promptBody === '') {
                continue;
            }

            foreach ($prompts as &$promptItem) {
                if ($promptItem['code'] === $code) {
                    $promptItem['body'] = $promptBody;
                }
            }
            unset($promptItem);
        }

        foreach ($prompts as $item) {
            $template = PromptTemplate::firstOrCreate(
                ['code' => $item['code']],
                [
                    'purpose' => $item['purpose'],
                    'title' => $item['title'],
                    'is_active' => true,
                ]
            );

            if ($template->versions()->exists()) {
                continue;
            }

            PromptVersion::create([
                'prompt_template_id' => $template->id,
                'version' => 1,
                'body' => $item['body'],
                'variables' => ['language'],
                'is_active' => true,
            ]);
        }

        $this->upgradeGenerationPrompt();
    }

    /**
     * Обновить промпт генерации, если в базе остался старый шаблон:
     * он просил «вопрос по фрагменту», из-за чего модель спрашивала о самом
     * тексте. Правки администратора при этом не затрагиваются.
     */
    private function upgradeGenerationPrompt(): void
    {
        $template = PromptTemplate::where('code', 'question_generation')->first();

        if ($template === null) {
            return;
        }

        $active = $template->activeVersion();

        $legacy = 'Сформулируй экзаменационный вопрос по фрагменту учебного материала на языке {language}. '
            .'Верни вопрос и 2–4 ключевых пункта ответа с цитатами из материала.';

        if ($active === null || trim((string) $active->body) !== $legacy) {
            return;
        }

        $body = 'Сформулируй ОДИН экзаменационный вопрос по фрагменту учебного материала на языке {language}. '
            .'Правила: ровно один вопрос и один вопросительный знак, нельзя объединять два вопроса '
            .'союзами «и», «а также», «или»; спрашивай только по сути материала и не упоминай '
            .'фрагмент, текст, документ, главу, раздел, рисунок или таблицу; если во фрагменте '
            .'несколько тем, выбери только первую и не упоминай остальные; верни 2–4 ключевых пункта, '
            .'каждый — законченное утверждение, которое прямо требуется вопросом; для каждого пункта '
            .'приведи дословную цитату из фрагмента; ответ — только JSON по схеме.';

        $nextVersion = (int) $template->versions()->max('version') + 1;

        $template->versions()->update(['is_active' => false]);

        PromptVersion::create([
            'prompt_template_id' => $template->id,
            'version' => $nextVersion,
            'body' => $body,
            'variables' => ['language'],
            'is_active' => true,
        ]);
    }
}

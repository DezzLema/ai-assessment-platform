<?php

namespace App\Services;

use App\Models\AiCredential;
use App\Models\AiModel;
use App\Models\AiModelSetting;
use App\Models\PromptTemplate;
use App\Models\PromptVersion;
use App\Models\User;
use App\Support\MobilePresenter;
use Illuminate\Support\Facades\DB;
use Illuminate\Validation\ValidationException;

class AiConfigService
{
    /**
     * Полная конфигурация ИИ для админки/Android.
     */
    public function payload(): array
    {
        $models = AiModel::query()->orderBy('id')->get()
            ->map(fn (AiModel $model): array => MobilePresenter::aiModel($model))
            ->all();

        $settings = AiModelSetting::query()
            ->where('is_active', true)
            ->orderBy('id')
            ->get()
            ->map(fn (AiModelSetting $setting): array => MobilePresenter::aiSetting($setting))
            ->all();

        $prompts = PromptTemplate::query()
            ->orderBy('id')
            ->get()
            ->map(fn (PromptTemplate $template): array => MobilePresenter::promptTemplate($template))
            ->all();

        return [
            'models' => $models,
            'settings' => $settings,
            'prompts' => $prompts,
            'hasApiKey' => $this->apiKey() !== null,
            'apiKeyHint' => $this->apiKeyHint(),
        ];
    }

    /**
     * Ключ облачной модели для ai-agent. Единственный источник — ключ,
     * сохранённый в админке (экран «ИИ»). Переменная окружения LLM_API_KEY
     * намеренно не используется, чтобы старый ключ с сервера не подменял
     * актуальный ключ из интерфейса.
     */
    public function apiKey(): ?string
    {
        try {
            $credential = AiCredential::query()->where('provider', 'llm')->first();
            $stored = $credential?->api_key;
        } catch (\Throwable) {
            return null;
        }

        if (is_string($stored) && trim($stored) !== '') {
            return trim($stored);
        }

        return null;
    }

    /** Подсказка для админки: не раскрывает ключ, только последние 4 символа. */
    public function apiKeyHint(): ?string
    {
        $key = $this->apiKey();

        if ($key === null) {
            return null;
        }

        $tail = substr($key, -4);

        return $tail !== '' ? '••••'.$tail : 'задан';
    }

    /** Пустое значение очищает сохранённый ключ. */
    public function setApiKey(?string $key, ?User $actor = null): void
    {
        $key = $key !== null ? trim($key) : null;

        // Старая запись могла быть зашифрована другим APP_KEY. Удаляем её
        // целиком, иначе Eloquent попытается расшифровать её при обновлении
        // и сохранение нового ключа упадёт с ошибкой MAC.
        DB::transaction(function () use ($key): void {
            AiCredential::query()->where('provider', 'llm')->delete();

            if ($key !== null && $key !== '') {
                AiCredential::create([
                    'provider' => 'llm',
                    'api_key' => $key,
                ]);
            }
        });
    }

    /**
     * Активная модель для назначения (`generation` / `evaluation`).
     */
    public function activeModel(string $purpose): ?AiModel
    {
        $setting = AiModelSetting::query()
            ->where('purpose', $purpose)
            ->where('is_active', true)
            ->latest('id')
            ->first();

        if ($setting === null) {
            return null;
        }

        return AiModel::query()
            ->where('code', $setting->model_code)
            ->where('is_active', true)
            ->first();
    }

    /**
     * Активная версия промпта по коду шаблона.
     */
    public function activePrompt(string $code): ?PromptVersion
    {
        $template = PromptTemplate::query()
            ->where('code', $code)
            ->where('is_active', true)
            ->first();

        return $template?->activeVersion();
    }

    /**
     * Параметры вызова ai-agent: выбранная модель и активный промпт.
     *
     * Ключи попадают в тело запроса `/questions/generate` и `/answers/grade`.
     * Если ничего не настроено, возвращается пустой массив — ИИ-сервис
     * использует значения по умолчанию из окружения.
     *
     * @return array{model?: string, prompt?: string, prompt_version?: int}
     */
    public function agentOptions(string $purpose, ?string $promptCode = null): array
    {
        $options = [];

        $model = $this->activeModel($purpose);

        if ($model !== null && $model->model_key !== '') {
            $options['model'] = (string) $model->model_key;
        }

        $code = $promptCode ?? ($purpose === 'generation' ? 'question_generation' : 'answer_evaluation');
        $prompt = $this->activePrompt($code);

        if ($prompt === null && $promptCode !== null) {
            $prompt = $this->activePrompt($purpose === 'generation' ? 'question_generation' : 'answer_evaluation');
        }

        if ($prompt !== null && trim((string) $prompt->body) !== '') {
            $options['prompt'] = (string) $prompt->body;
            $options['prompt_version'] = (int) $prompt->version;
        }

        return $options;
    }

    public function setModel(string $purpose, string $modelCode, ?User $actor = null): AiModelSetting
    {
        if (! in_array($purpose, ['generation', 'evaluation'], true)) {
            throw ValidationException::withMessages([
                'purpose' => ['Назначение должно быть generation или evaluation.'],
            ]);
        }

        $model = AiModel::where('code', $modelCode)->where('is_active', true)->first();

        if ($model === null) {
            throw ValidationException::withMessages([
                'model_code' => ['Модель не найдена.'],
            ]);
        }

        return DB::transaction(function () use ($purpose, $model, $actor): AiModelSetting {
            AiModelSetting::where('purpose', $purpose)
                ->where('is_active', true)
                ->update(['is_active' => false, 'updated_at' => now()]);

            return AiModelSetting::create([
                'purpose' => $purpose,
                'model_code' => $model->code,
                'parameters' => $model->default_parameters,
                'is_active' => true,
                'updated_by' => $actor?->id,
            ]);
        });
    }

    /**
     * Промпт не перезаписывается: сохраняется новая версия и становится активной.
     */
    public function savePrompt(
        string $code,
        string $body,
        ?string $title = null,
        ?string $purpose = null,
        ?User $actor = null
    ): PromptTemplate {
        $body = trim($body);

        if ($body === '') {
            throw ValidationException::withMessages([
                'body' => ['Текст промпта не может быть пустым.'],
            ]);
        }

        $purpose ??= $code === 'question_generation' ? 'generation' : 'evaluation';

        return DB::transaction(function () use ($code, $body, $title, $purpose, $actor): PromptTemplate {
            $template = PromptTemplate::firstOrCreate(
                ['code' => $code],
                [
                    'purpose' => $purpose,
                    'title' => $title ?? $code,
                    'is_active' => true,
                ]
            );

            $nextVersion = (int) PromptVersion::where('prompt_template_id', $template->id)
                ->max('version') + 1;

            PromptVersion::where('prompt_template_id', $template->id)
                ->where('is_active', true)
                ->update(['is_active' => false, 'updated_at' => now()]);

            PromptVersion::create([
                'prompt_template_id' => $template->id,
                'version' => $nextVersion,
                'body' => $body,
                'variables' => ['language'],
                'is_active' => true,
                'created_by' => $actor?->id,
            ]);

            return $template->refresh();
        });
    }
}

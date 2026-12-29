<?php

namespace App\Services;

use App\Models\AiModel;
use App\Models\AiModelSetting;
use App\Models\User;
use App\Support\MobilePresenter;
use Illuminate\Support\Facades\DB;
use Illuminate\Validation\ValidationException;

class AiConfigService
{
    /**
     * Конфигурация ИИ для админки и мобильного клиента.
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

        return [
            'models' => $models,
            'settings' => $settings,
            // Промпты живут в ai-agent; пустой массив оставлен для старых
            // сборок мобильного клиента.
            'prompts' => [],
            'hasApiKey' => $this->apiKey() !== null,
            'apiKeyHint' => $this->apiKeyHint(),
        ];
    }

    /**
     * Ключ модели берём только из LLM_API_KEY, в базе он не хранится.
     */
    public function apiKey(): ?string
    {
        $fromEnv = config('services.llm.api_key');

        if (is_string($fromEnv) && trim($fromEnv) !== '') {
            return trim($fromEnv);
        }

        return null;
    }

    /** Подсказка для админки: только последние 4 символа ключа. */
    public function apiKeyHint(): ?string
    {
        $key = $this->apiKey();

        if ($key === null) {
            return null;
        }

        $tail = substr($key, -4);

        return $tail !== '' ? '••••'.$tail : 'задан';
    }

    /**
     * Активная модель для назначения: generation или evaluation.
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
     * Параметры вызова ai-agent: модель, выбранная в админке.
     *
     * @return array{model?: string}
     */
    public function agentOptions(string $purpose): array
    {
        $options = [];

        $model = $this->activeModel($purpose);

        if ($model !== null && $model->model_key !== '') {
            $options['model'] = (string) $model->model_key;
        }

        return $options;
    }

    // Переключает модель для назначения, старую настройку гасит.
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
}

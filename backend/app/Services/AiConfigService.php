<?php

namespace App\Services;

use App\Models\AiCredential;
use App\Models\AiModel;
use App\Models\AiModelSetting;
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

        return [
            'models' => $models,
            'settings' => $settings,
            // Промпты задаются в ai-agent. Пустой массив оставлен для
            // совместимости со старыми сборками мобильных клиентов.
            'prompts' => [],
            'hasApiKey' => $this->apiKey() !== null,
            'apiKeyHint' => $this->apiKeyHint(),
        ];
    }

    /**
     * Ключ облачной модели для ai-agent.
     *
     * Приоритет: ключ, сохранённый в админке (экран «ИИ»); если его нет —
     * ключ из окружения (`LLM_API_KEY`). Так проект разворачивается на чужом
     * сервере без ручных действий: ключ задаётся в .env, а админка остаётся
     * способом заменить его без перезапуска контейнеров.
     */
    public function apiKey(): ?string
    {
        try {
            $credential = AiCredential::query()->where('provider', 'llm')->first();
            $stored = $credential?->api_key;
        } catch (\Throwable) {
            $stored = null;
        }

        if (is_string($stored) && trim($stored) !== '') {
            return trim($stored);
        }

        $fromEnv = config('services.llm.api_key');

        if (is_string($fromEnv) && trim($fromEnv) !== '') {
            return trim($fromEnv);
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
     * Параметры вызова ai-agent: выбранная в админке модель.
     *
     * Ключи попадают в тело запроса `/questions/generate` и `/answers/grade`.
     * Если ничего не настроено, возвращается пустой массив — ИИ-сервис
     * использует значения по умолчанию из окружения.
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

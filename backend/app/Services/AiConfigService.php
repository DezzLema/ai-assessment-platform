<?php

namespace App\Services;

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
        ];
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

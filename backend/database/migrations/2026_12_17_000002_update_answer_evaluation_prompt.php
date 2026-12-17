<?php

use App\Models\PromptTemplate;
use Illuminate\Database\Migrations\Migration;

/**
 * Подтягивает активный промпт проверки ответов к новой модели оценки.
 *
 * Файл engine/prompts.py задаёт системный промпт по умолчанию, но админский
 * prompt из prompt_versions имеет приоритет. Без этой миграции production
 * продолжает использовать старую короткую инструкцию из базы.
 */
return new class extends Migration
{
    public function up(): void
    {
        $path = database_path('prompts/answer_evaluation.txt');

        if (! is_file($path)) {
            return;
        }

        $body = trim((string) file_get_contents($path));

        if ($body === '') {
            return;
        }

        $template = PromptTemplate::query()
            ->where('code', 'answer_evaluation')
            ->first();

        if ($template === null) {
            return;
        }

        $nextVersion = (int) $template->versions()->max('version') + 1;

        $template->versions()
            ->where('is_active', true)
            ->update(['is_active' => false, 'updated_at' => now()]);

        $template->versions()->create([
            'version' => $nextVersion,
            'body' => $body,
            'variables' => ['language'],
            'is_active' => true,
        ]);
    }

    public function down(): void
    {
        // История версий сохраняется, откат промпта выполняется вручную.
    }
};

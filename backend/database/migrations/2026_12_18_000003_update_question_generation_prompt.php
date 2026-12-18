<?php

use App\Models\PromptTemplate;
use Illuminate\Database\Migrations\Migration;

/**
 * Подтягивает активный промпт генерации вопросов к последней модели
 * ветки feature/ai-agent (коммит 2a368cbe5534b6df3a9629e4038ef000752971bb).
 *
 * Без этой миграции в базе оставалась старая короткая инструкция, и она
 * перекрывала полный GENERATION_SYSTEM из ai-agent/engine/prompts.py.
 */
return new class extends Migration
{
    public function up(): void
    {
        $path = database_path('prompts/question_generation.txt');

        if (! is_file($path)) {
            return;
        }

        $body = trim((string) file_get_contents($path));

        if ($body === '') {
            return;
        }

        $template = PromptTemplate::query()
            ->where('code', 'question_generation')
            ->first();

        if ($template === null) {
            return;
        }

        $active = $template->versions()
            ->where('is_active', true)
            ->first();

        if ($active !== null && trim((string) $active->body) === $body) {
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

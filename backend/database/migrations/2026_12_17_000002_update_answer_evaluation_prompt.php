<?php

use App\Models\PromptTemplate;
use Illuminate\Database\Migrations\Migration;

// Подтягивает промпт проверки ответов из database/prompts к новой модели оценки.
// Админский промпт из prompt_versions важнее дефолтного из engine/prompts.py.
return new class extends Migration
{
    // Создаём новую активную версию промпта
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

    // Откат не нужен: история версий остаётся, промпт меняется вручную
    public function down(): void
    {
    }
};

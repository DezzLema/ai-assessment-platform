<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

/**
 * Привязка контента к тестам.
 *
 * Вопросы, материалы, фрагменты, попытки и задачи генерации получают
 * `assessment_id`. Материалы и фрагменты дополнительно связываются между
 * собой через `material_id`, чтобы фрагменты одного файла нельзя было
 * случайно удалить при загрузке другого материала того же предмета.
 */
return new class extends Migration
{
    /** @var array<int, string> */
    private array $contentTables = [
        'questions',
        'materials',
        'material_chunks',
        'assessment_attempts',
        'generation_jobs',
    ];

    public function up(): void
    {
        foreach ($this->contentTables as $tableName) {
            Schema::table($tableName, function (Blueprint $table) {
                $table->foreignId('assessment_id')->nullable()->constrained('assessments')->nullOnDelete();
                $table->index('assessment_id');
            });
        }

        Schema::table('material_chunks', function (Blueprint $table) {
            $table->foreignId('material_id')->nullable()->constrained('materials')->nullOnDelete();
            $table->index('material_id');
        });
    }

    public function down(): void
    {
        Schema::table('material_chunks', function (Blueprint $table) {
            $table->dropConstrainedForeignId('material_id');
        });

        foreach (array_reverse($this->contentTables) as $tableName) {
            Schema::table($tableName, function (Blueprint $table) {
                $table->dropConstrainedForeignId('assessment_id');
            });
        }
    }
};

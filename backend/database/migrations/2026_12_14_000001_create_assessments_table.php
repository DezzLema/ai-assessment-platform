<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

/**
 * Тесты (assessments) как самостоятельная сущность.
 *
 * До этой миграции тест был «размазан» по полям предмета `subjects`
 * (`duration_minutes`, `questions_count`, `passing_score` и т.д.), поэтому у
 * одного предмета физически не могло быть двух тестов. Теперь настройки
 * проведения живут в отдельной таблице, а у предмета есть минимум один
 * тест по умолчанию (см. backfill-миграцию).
 */
return new class extends Migration
{
    public function up(): void
    {
        Schema::create('assessments', function (Blueprint $table) {
            $table->id();
            $table->uuid('external_id')->unique();
            $table->foreignId('subject_id')
                ->constrained()
                ->cascadeOnDelete();
            $table->string('name');
            $table->text('description')->nullable();
            $table->boolean('is_default')->default(false);
            $table->string('code', 50)->nullable();
            $table->string('status', 30)->default('published');
            $table->timestamp('available_from')->nullable();
            $table->timestamp('available_until')->nullable();
            $table->unsignedSmallInteger('duration_minutes')->default(20);
            $table->unsignedSmallInteger('questions_count')->default(10);
            $table->string('timezone', 64)->default('Europe/Moscow');
            $table->decimal('passing_score', 5, 2)->default(60);
            $table->unsignedSmallInteger('max_attempts')->nullable();
            $table->boolean('shuffle_questions')->default(true);
            $table->boolean('show_results_immediately')->default(true);
            $table->timestamp('published_at')->nullable();
            $table->foreignId('created_by')
                ->nullable()
                ->constrained('users')
                ->nullOnDelete();
            $table->timestamps();
            $table->softDeletes();

            $table->index(['subject_id', 'is_default']);
            $table->index(['subject_id', 'status']);
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('assessments');
    }
};

<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

/**
 * Вопросы внутри попытки (docs/exam-flow.md §2).
 *
 * Попытка — это набор вопросов, а не один вопрос. Снимок формулировки,
 * ключевых пунктов и максимального балла хранится здесь, поэтому
 * последующие правки банка не меняют уже начатую попытку.
 */
return new class extends Migration
{
    public function up(): void
    {
        if (! Schema::hasTable('attempt_questions')) {
            Schema::create('attempt_questions', function (Blueprint $table) {
                $table->id();
                $table->uuid('external_id')->unique();
                $table->foreignId('assessment_attempt_id')
                    ->constrained()
                    ->cascadeOnDelete();
                $table->foreignId('question_id')
                    ->nullable()
                    ->constrained()
                    ->nullOnDelete();
                $table->unsignedInteger('position');
                $table->longText('text');
                $table->json('points')->nullable();
                $table->decimal('max_score', 6, 2)->default(1);
                $table->string('status', 30)->default('not_answered');
                $table->longText('answer')->nullable();
                $table->decimal('score', 6, 2)->nullable();
                $table->text('feedback')->nullable();
                $table->timestamp('answered_at')->nullable();
                $table->timestamp('skipped_at')->nullable();
                $table->timestamp('visited_at')->nullable();
                $table->string('source', 20)->default('bank');
                $table->timestamps();

                $table->unique(['assessment_attempt_id', 'position']);
                $table->index(['assessment_attempt_id', 'status']);
            });
        }

        if (! Schema::hasColumn('assessment_attempts', 'questions_count')) {
            Schema::table('assessment_attempts', function (Blueprint $table) {
                // Количество вопросов фиксируется при старте: оно не должно
                // зависеть от будущих правок предмета.
                $table->unsignedInteger('questions_count')->default(0);
            });
        }
    }

    public function down(): void
    {
        if (Schema::hasColumn('assessment_attempts', 'questions_count')) {
            Schema::table('assessment_attempts', function (Blueprint $table) {
                $table->dropColumn('questions_count');
            });
        }

        Schema::dropIfExists('attempt_questions');
    }
};

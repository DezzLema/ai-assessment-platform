<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    // Сообщения диалога внутри попытки: вопрос, ответ, комментарий модели
    public function up(): void
    {
        Schema::create('attempt_messages', function (Blueprint $table) {
            $table->id();
            $table->foreignId('assessment_attempt_id')
                ->constrained()
                ->cascadeOnDelete();
            $table->string('role');
            $table->text('content');
            $table->json('metadata')->nullable();
            $table->timestamps();

            $table->index(['assessment_attempt_id', 'created_at']);
        });
    }

    // Откат миграции
    public function down(): void
    {
        Schema::dropIfExists('attempt_messages');
    }
};
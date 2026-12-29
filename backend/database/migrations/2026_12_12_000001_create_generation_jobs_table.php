<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    // Задачи фоновой генерации вопросов
    public function up(): void
    {
        Schema::create('generation_jobs', function (Blueprint $table): void {
            $table->id();
            $table->uuid('external_id')->unique();
            $table->foreignId('subject_id')->constrained()->cascadeOnDelete();
            $table->foreignId('user_id')->nullable()->constrained()->nullOnDelete();
            $table->unsignedInteger('requested')->default(0);
            $table->unsignedInteger('created_count')->default(0);
            $table->string('status', 20)->default('queued');
            $table->text('error')->nullable();
            $table->timestamps();

            $table->index(['status', 'created_at']);
        });
    }

    // Откат миграции
    public function down(): void
    {
        Schema::dropIfExists('generation_jobs');
    }
};

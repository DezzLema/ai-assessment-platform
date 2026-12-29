<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

// Банк вопросов, материалы и настройки ИИ. Раньше жили только в Android,
// теперь это общие серверные таблицы: правки видны и в вебе, и на телефоне.
return new class extends Migration
{
    // Создаём таблицы контента и настроек ИИ
    public function up(): void
    {
        Schema::create('questions', function (Blueprint $table) {
            $table->id();
            $table->uuid('external_id')->unique();
            $table->foreignId('subject_id')->constrained()->cascadeOnDelete();
            $table->longText('text');
            $table->string('type', 30)->default('open');
            $table->decimal('max_score', 6, 2)->default(1);
            $table->text('explanation')->nullable();
            $table->boolean('is_generated')->default(false);
            $table->string('generation_model_code', 100)->nullable();
            $table->string('prompt_code', 100)->nullable();
            $table->string('status', 30)->default('active');
            $table->unsignedInteger('version')->default(1);
            $table->unsignedBigInteger('created_by')->nullable();
            $table->softDeletes();
            $table->timestamps();

            $table->index(['subject_id', 'status']);
        });

        Schema::create('question_points', function (Blueprint $table) {
            $table->id();
            $table->foreignId('question_id')->constrained()->cascadeOnDelete();
            $table->unsignedInteger('position');
            $table->text('text');
            $table->text('quote')->nullable();
            $table->decimal('weight', 5, 2)->default(1);
            $table->timestamps();

            $table->unique(['question_id', 'position']);
        });

        Schema::create('materials', function (Blueprint $table) {
            $table->id();
            $table->uuid('external_id')->unique();
            $table->foreignId('subject_id')->constrained()->cascadeOnDelete();
            $table->unsignedBigInteger('uploaded_by')->nullable();
            $table->string('original_name', 255);
            $table->string('storage_disk', 50)->default('local');
            $table->string('storage_key', 500)->unique();
            $table->string('mime_type', 150);
            $table->unsignedBigInteger('size_bytes');
            $table->string('checksum_sha256', 64);
            $table->unsignedInteger('version')->default(1);
            $table->string('status', 30)->default('uploaded');
            $table->text('error_message')->nullable();
            $table->softDeletes();
            $table->timestamps();

            $table->index(['subject_id', 'status']);
        });

        Schema::create('ai_models', function (Blueprint $table) {
            $table->id();
            $table->string('code', 100)->unique();
            $table->string('provider', 50);
            $table->string('model_key', 150);
            $table->string('display_name', 150);
            $table->json('capabilities')->nullable();
            $table->json('default_parameters')->nullable();
            $table->boolean('is_active')->default(true);
            $table->timestamps();
        });

        Schema::create('ai_model_settings', function (Blueprint $table) {
            $table->id();
            $table->string('purpose', 30);
            $table->string('model_code', 100);
            $table->json('parameters')->nullable();
            $table->boolean('is_active')->default(true);
            $table->unsignedBigInteger('updated_by')->nullable();
            $table->timestamps();

            $table->index(['purpose', 'is_active']);
        });

        Schema::create('prompt_templates', function (Blueprint $table) {
            $table->id();
            $table->string('code', 100)->unique();
            $table->string('purpose', 30);
            $table->string('title', 150);
            $table->text('description')->nullable();
            $table->boolean('is_active')->default(true);
            $table->timestamps();
        });

        Schema::create('prompt_versions', function (Blueprint $table) {
            $table->id();
            $table->foreignId('prompt_template_id')->constrained()->cascadeOnDelete();
            $table->unsignedInteger('version');
            $table->longText('body');
            $table->json('variables')->nullable();
            $table->string('model_code', 100)->nullable();
            $table->boolean('is_active')->default(false);
            $table->unsignedBigInteger('created_by')->nullable();
            $table->timestamps();

            $table->unique(['prompt_template_id', 'version']);
            $table->index(['prompt_template_id', 'is_active']);
        });

        Schema::create('audit_logs', function (Blueprint $table) {
            $table->id();
            $table->unsignedBigInteger('actor_id')->nullable();
            $table->string('action', 100);
            $table->string('entity_type', 100)->nullable();
            $table->uuid('entity_id')->nullable();
            $table->json('before_state')->nullable();
            $table->json('after_state')->nullable();
            $table->string('ip', 45)->nullable();
            $table->text('user_agent')->nullable();
            $table->timestamp('created_at')->useCurrent();

            $table->index(['actor_id']);
            $table->index(['entity_type', 'entity_id']);
        });
    }

    // Откат миграции
    public function down(): void
    {
        Schema::dropIfExists('audit_logs');
        Schema::dropIfExists('prompt_versions');
        Schema::dropIfExists('prompt_templates');
        Schema::dropIfExists('ai_model_settings');
        Schema::dropIfExists('ai_models');
        Schema::dropIfExists('materials');
        Schema::dropIfExists('question_points');
        Schema::dropIfExists('questions');
    }
};

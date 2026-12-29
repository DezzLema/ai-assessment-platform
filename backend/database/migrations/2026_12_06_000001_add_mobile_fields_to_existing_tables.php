<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Schema;
use Illuminate\Support\Str;

// Поля для мобильного клиента, которых не было в первой веб-схеме.
// Таблицы не переименовываются, старый веб-API продолжает работать.
return new class extends Migration
{
    // Дополняем существующие таблицы мобильными полями
    public function up(): void
    {
        Schema::table('directions', function (Blueprint $table) {
            $table->uuid('external_id')->nullable()->unique();
            $table->string('code', 50)->nullable()->unique();
            $table->unsignedInteger('sort_order')->default(0);
            $table->boolean('is_active')->default(true);
        });

        Schema::table('users', function (Blueprint $table) {
            $table->uuid('external_id')->nullable()->unique();
            $table->string('status', 30)->default('active')->index();
            $table->boolean('is_protected')->default(false);
            $table->string('locale', 10)->default('ru');
            $table->timestamp('last_login_at')->nullable();
            $table->timestamp('password_changed_at')->nullable();
            $table->unsignedInteger('failed_login_attempts')->default(0);
            $table->timestamp('locked_until')->nullable();
            $table->timestamp('deletion_requested_at')->nullable();
            $table->timestamp('purge_after')->nullable();
            $table->unsignedBigInteger('created_by')->nullable()->index();
            $table->softDeletes();
        });

        Schema::table('subjects', function (Blueprint $table) {
            $table->uuid('external_id')->nullable()->unique();
            $table->uuid('assessment_external_id')->nullable()->unique();
            $table->string('code', 50)->nullable()->unique();
            $table->string('status', 30)->default('published')->index();
            $table->timestamp('available_from')->nullable();
            $table->timestamp('available_until')->nullable();
            $table->unsignedInteger('duration_minutes')->default(20);
            $table->unsignedInteger('questions_count')->default(10);
            $table->string('timezone', 64)->default('Europe/Samara');
            $table->decimal('passing_score', 5, 2)->default(60);
            $table->boolean('shuffle_questions')->default(true);
            $table->boolean('show_results_immediately')->default(true);
            $table->timestamp('published_at')->nullable();
            $table->unsignedBigInteger('created_by')->nullable()->index();
            $table->softDeletes();
        });

        Schema::table('assessment_attempts', function (Blueprint $table) {
            $table->uuid('external_id')->nullable()->unique();
            $table->unsignedInteger('attempt_number')->default(1);
            $table->timestamp('expires_at')->nullable();
            $table->timestamp('submitted_at')->nullable();
            $table->timestamp('finished_at')->nullable();
            $table->unsignedInteger('duration_seconds')->nullable();
            $table->decimal('earned_points', 8, 2)->nullable();
            $table->decimal('max_points', 8, 2)->nullable();
            $table->decimal('percent', 5, 2)->nullable();
            $table->string('grade_code', 10)->nullable();
            $table->boolean('needs_review')->default(false);
            $table->string('source', 20)->default('web')->index();
            $table->json('settings')->nullable();

            $table->index(['subject_id', 'status']);
        });

        Schema::table('attempt_messages', function (Blueprint $table) {
            $table->uuid('external_id')->nullable()->unique();
            $table->unsignedInteger('sequence')->default(0);
            $table->string('message_type', 30)->default('feedback');
            $table->uuid('question_external_id')->nullable();
            $table->string('content_format', 20)->default('text');

            $table->index(['assessment_attempt_id', 'sequence']);
        });

        // Заполняем external_id у уже существующих записей
        $this->backfillExternalIds();
    }

    // Откат миграции
    public function down(): void
    {
        Schema::table('attempt_messages', function (Blueprint $table) {
            $table->dropIndex(['assessment_attempt_id', 'sequence']);
            $table->dropUnique(['external_id']);
            $table->dropColumn([
                'external_id',
                'sequence',
                'message_type',
                'question_external_id',
                'content_format',
            ]);
        });

        Schema::table('assessment_attempts', function (Blueprint $table) {
            $table->dropIndex(['subject_id', 'status']);
            $table->dropUnique(['external_id']);
            $table->dropColumn([
                'external_id',
                'attempt_number',
                'expires_at',
                'submitted_at',
                'finished_at',
                'duration_seconds',
                'earned_points',
                'max_points',
                'percent',
                'grade_code',
                'needs_review',
                'source',
                'settings',
            ]);
        });

        Schema::table('subjects', function (Blueprint $table) {
            $table->dropSoftDeletes();
            $table->dropUnique(['external_id']);
            $table->dropUnique(['assessment_external_id']);
            $table->dropUnique(['code']);
            $table->dropColumn([
                'external_id',
                'assessment_external_id',
                'code',
                'status',
                'available_from',
                'available_until',
                'duration_minutes',
                'questions_count',
                'timezone',
                'passing_score',
                'shuffle_questions',
                'show_results_immediately',
                'published_at',
                'created_by',
            ]);
        });

        Schema::table('users', function (Blueprint $table) {
            $table->dropSoftDeletes();
            $table->dropUnique(['external_id']);
            $table->dropColumn([
                'external_id',
                'status',
                'is_protected',
                'locale',
                'last_login_at',
                'password_changed_at',
                'failed_login_attempts',
                'locked_until',
                'deletion_requested_at',
                'purge_after',
                'created_by',
            ]);
        });

        Schema::table('directions', function (Blueprint $table) {
            $table->dropUnique(['external_id']);
            $table->dropUnique(['code']);
            $table->dropColumn(['external_id', 'code', 'sort_order', 'is_active']);
        });
    }

    // Проставляет UUID записям, у которых ещё нет external_id
    private function backfillExternalIds(): void
    {
        foreach (['users', 'directions', 'subjects'] as $tableName) {
            DB::table($tableName)
                ->whereNull('external_id')
                ->orderBy('id')
                ->pluck('id')
                ->each(function ($id) use ($tableName): void {
                    DB::table($tableName)
                        ->where('id', $id)
                        ->update(['external_id' => (string) Str::uuid()]);
                });
        }

        DB::table('subjects')
            ->whereNull('assessment_external_id')
            ->orderBy('id')
            ->pluck('id')
            ->each(function ($id): void {
                DB::table('subjects')
                    ->where('id', $id)
                    ->update(['assessment_external_id' => (string) Str::uuid()]);
            });
    }
};

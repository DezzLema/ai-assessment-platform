<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    // Счётчик пропущенных при генерации вопросов
    public function up(): void
    {
        Schema::table('generation_jobs', function (Blueprint $table): void {
            $table->unsignedInteger('skipped_count')->default(0)->after('created_count');
        });
    }

    // Откат миграции
    public function down(): void
    {
        Schema::table('generation_jobs', function (Blueprint $table): void {
            $table->dropColumn('skipped_count');
        });
    }
};

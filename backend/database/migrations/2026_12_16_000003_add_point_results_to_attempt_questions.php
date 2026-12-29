<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    // Результаты проверки по каждому пункту вопроса
    public function up(): void
    {
        Schema::table('attempt_questions', function (Blueprint $table): void {
            if (! Schema::hasColumn('attempt_questions', 'point_results')) {
                $table->json('point_results')->nullable()->after('points');
            }
        });
    }

    // Откат миграции
    public function down(): void
    {
        Schema::table('attempt_questions', function (Blueprint $table): void {
            if (Schema::hasColumn('attempt_questions', 'point_results')) {
                $table->dropColumn('point_results');
            }
        });
    }
};

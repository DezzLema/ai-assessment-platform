<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::table('attempt_questions', function (Blueprint $table): void {
            if (! Schema::hasColumn('attempt_questions', 'point_results')) {
                $table->json('point_results')->nullable()->after('points');
            }
        });
    }

    public function down(): void
    {
        Schema::table('attempt_questions', function (Blueprint $table): void {
            if (Schema::hasColumn('attempt_questions', 'point_results')) {
                $table->dropColumn('point_results');
            }
        });
    }
};

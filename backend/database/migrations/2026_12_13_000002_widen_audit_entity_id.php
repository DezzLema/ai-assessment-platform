<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /**
     * entity_id в журнале аудита может быть кодом («cloud-generator»,
     * «question_generation»), а не UUID: в Postgres колонка uuid падала на таких
     * значениях (500 при сохранении модели ИИ и промпта).
     */
    public function up(): void
    {
        Schema::table('audit_logs', function (Blueprint $table): void {
            $table->string('entity_id', 191)->nullable()->change();
        });
    }

    public function down(): void
    {
        Schema::table('audit_logs', function (Blueprint $table): void {
            $table->uuid('entity_id')->nullable()->change();
        });
    }
};

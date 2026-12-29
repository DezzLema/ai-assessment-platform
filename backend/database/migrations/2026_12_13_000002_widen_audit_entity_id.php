<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    // entity_id в журнале аудита бывает кодом, а не UUID: тип uuid падал
    // на таких значениях в Postgres, поэтому меняем на строку
    public function up(): void
    {
        Schema::table('audit_logs', function (Blueprint $table): void {
            $table->string('entity_id', 191)->nullable()->change();
        });
    }

    // Откат миграции
    public function down(): void
    {
        Schema::table('audit_logs', function (Blueprint $table): void {
            $table->uuid('entity_id')->nullable()->change();
        });
    }
};

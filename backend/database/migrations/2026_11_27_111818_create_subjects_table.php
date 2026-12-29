<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    // Предметы (дисциплины)
    public function up(): void
    {
        Schema::create('subjects', function (Blueprint $table) {
            $table->id();
            $table->string('name');
            $table->text('description')->nullable();
            $table->boolean('is_active')->default(true);
            $table->unsignedInteger('max_attempts')->nullable();
            $table->timestamps();
        });
    }

    // Откат миграции
    public function down(): void
    {
        Schema::dropIfExists('subjects');
    }
};

<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    // Ключи доступа к ИИ-провайдерам
    public function up(): void
    {
        Schema::create('ai_credentials', function (Blueprint $table): void {
            $table->id();
            $table->string('provider', 50)->unique();
            // Ключ лежит в зашифрованном виде (cast encrypted в модели)
            $table->text('api_key')->nullable();
            $table->timestamps();
        });
    }

    // Откат миграции
    public function down(): void
    {
        Schema::dropIfExists('ai_credentials');
    }
};

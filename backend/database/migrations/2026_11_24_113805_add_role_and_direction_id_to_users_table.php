<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    // Добавляем пользователю роль и направление
    public function up(): void
    {
        Schema::table('users', function (Blueprint $table) {
            $table->string('role')->default('user')->index();
            $table->foreignId('direction_id')
                ->nullable()
                ->constrained('directions')
                ->nullOnDelete();
        });
    }

    // Откат миграции
    public function down(): void
    {
        Schema::table('users', function (Blueprint $table) {
            $table->dropForeign(['direction_id']);
            $table->dropColumn(['direction_id', 'role']);
        });
    }
};

<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

// Уникальность фрагментов считается по файлу, а не по предмету. Раньше
// у предмета был один материал и работал ключ (subject_id, chunk_index).
// Теперь нумерация начинается заново для каждого файла.
return new class extends Migration
{
    // Меняем уникальный ключ на (material_id, chunk_index)
    public function up(): void
    {
        Schema::table('material_chunks', function (Blueprint $table) {
            $table->dropUnique(['subject_id', 'chunk_index']);
        });

        Schema::table('material_chunks', function (Blueprint $table) {
            $table->unique(['material_id', 'chunk_index']);
            $table->index(['assessment_id', 'eligible']);
        });
    }

    // Откат миграции
    public function down(): void
    {
        Schema::table('material_chunks', function (Blueprint $table) {
            $table->dropUnique(['material_id', 'chunk_index']);
            $table->dropIndex(['assessment_id', 'eligible']);
        });

        Schema::table('material_chunks', function (Blueprint $table) {
            $table->unique(['subject_id', 'chunk_index']);
        });
    }
};

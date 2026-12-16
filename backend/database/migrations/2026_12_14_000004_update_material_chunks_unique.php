<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

/**
 * Уникальность фрагментов теперь считается в рамках файла, а не предмета.
 *
 * Раньше у предмета мог быть только один материал: `(subject_id, chunk_index)`
 * был уникальным. После появления тестов и нескольких материалов одного
 * предмета нумерация фрагментов начинается заново для каждого файла, поэтому
 * ограничение переносится на `(material_id, chunk_index)`.
 */
return new class extends Migration
{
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

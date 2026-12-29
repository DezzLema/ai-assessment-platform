<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    // Фрагменты материала, по которым генерируются вопросы
    public function up(): void
    {
        Schema::create('material_chunks', function (Blueprint $table) {
            $table->id();
            $table->foreignId('subject_id')
                ->constrained()
                ->cascadeOnDelete();
            $table->unsignedInteger('chunk_index');
            $table->longText('text');
            // eligible — по фрагменту можно генерировать вопросы
            $table->boolean('eligible')->default(false);
            $table->string('skip_reason')->nullable();
            $table->timestamps();

            $table->unique(['subject_id', 'chunk_index']);
            $table->index(['subject_id', 'eligible']);
        });
    }

    // Откат миграции
    public function down(): void
    {
        Schema::dropIfExists('material_chunks');
    }
};
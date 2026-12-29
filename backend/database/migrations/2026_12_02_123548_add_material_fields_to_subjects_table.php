<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    // Поля загруженного материала в предмете
    public function up(): void
    {
        Schema::table('subjects', function (Blueprint $table) {
            $table->string('material_path')->nullable();
            $table->string('material_original_name')->nullable();
            $table->string('material_mime_type')->nullable();
            $table->timestamp('material_uploaded_at')->nullable();
        });
    }

    // Откат миграции
    public function down(): void
    {
        Schema::table('subjects', function (Blueprint $table) {
            $table->dropColumn([
                'material_path',
                'material_original_name',
                'material_mime_type',
                'material_uploaded_at',
            ]);
        });
    }
};
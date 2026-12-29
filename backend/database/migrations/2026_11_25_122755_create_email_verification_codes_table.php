<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    // Коды подтверждения почты при регистрации (хранится только хеш)
    public function up(): void
    {
        Schema::create('email_verification_codes', function (Blueprint $table) {
            $table->id();
            $table->string('email')->unique();
            $table->string('code_hash');
            $table->timestamp('expires_at');
            $table->timestamp('last_sent_at');
            $table->unsignedSmallInteger('attempts')->default(0);
            $table->timestamps();

            $table->index('expires_at');
        });
    }

    // Откат миграции
    public function down(): void
    {
        Schema::dropIfExists('email_verification_codes');
    }
};

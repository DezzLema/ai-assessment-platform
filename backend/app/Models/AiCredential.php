<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

/**
 * Секреты облачной модели. Ключ хранится зашифрованным (APP_KEY) и никогда
 * не отдаётся клиентам целиком — только подсказка из последних символов.
 */
class AiCredential extends Model
{
    protected $fillable = ['provider', 'api_key'];

    protected function casts(): array
    {
        return [
            'api_key' => 'encrypted',
        ];
    }
}

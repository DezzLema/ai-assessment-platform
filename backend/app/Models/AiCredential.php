<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

/**
 * Ключ облачной модели: лежит в базе зашифрованным, клиенту отдаём только маску.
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

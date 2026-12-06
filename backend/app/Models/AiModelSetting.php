<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class AiModelSetting extends Model
{
    protected $table = 'ai_model_settings';

    protected $fillable = [
        'purpose',
        'model_code',
        'parameters',
        'is_active',
        'updated_by',
    ];

    protected function casts(): array
    {
        return [
            'parameters' => 'array',
            'is_active' => 'boolean',
        ];
    }
}

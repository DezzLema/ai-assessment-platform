<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class AiModel extends Model
{
    protected $table = 'ai_models';

    protected $fillable = [
        'code',
        'provider',
        'model_key',
        'display_name',
        'capabilities',
        'default_parameters',
        'is_active',
    ];

    protected function casts(): array
    {
        return [
            'capabilities' => 'array',
            'default_parameters' => 'array',
            'is_active' => 'boolean',
        ];
    }
}

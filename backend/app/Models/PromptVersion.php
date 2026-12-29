<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class PromptVersion extends Model
{
    protected $fillable = [
        'prompt_template_id',
        'version',
        'body',
        'variables',
        'model_code',
        'is_active',
        'created_by',
    ];

    protected function casts(): array
    {
        return [
            'version' => 'integer',
            'variables' => 'array',
            'is_active' => 'boolean',
        ];
    }

    /**
     * Шаблон, к которому относится версия.
     *
     * @return BelongsTo<PromptTemplate, $this>
     */
    public function template(): BelongsTo
    {
        return $this->belongsTo(PromptTemplate::class, 'prompt_template_id');
    }
}

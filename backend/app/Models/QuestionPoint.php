<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class QuestionPoint extends Model
{
    protected $fillable = [
        'question_id',
        'position',
        'text',
        'quote',
        'weight',
    ];

    protected function casts(): array
    {
        return [
            'position' => 'integer',
            'weight' => 'float',
        ];
    }

    /**
     * Вопрос, к которому относится пункт.
     *
     * @return BelongsTo<Question, $this>
     */
    public function question(): BelongsTo
    {
        return $this->belongsTo(Question::class);
    }
}

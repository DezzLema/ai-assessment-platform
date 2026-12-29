<?php

namespace App\Models;

use App\Models\Concerns\HasExternalId;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Database\Eloquent\Relations\HasMany;

class Question extends Model
{
    use HasExternalId;

    protected $fillable = [
        'external_id',
        'subject_id',
        'assessment_id',
        'text',
        'type',
        'max_score',
        'explanation',
        'is_generated',
        'generation_model_code',
        'prompt_code',
        'status',
        'version',
        'created_by',
    ];

    protected function casts(): array
    {
        return [
            'max_score' => 'float',
            'is_generated' => 'boolean',
            'version' => 'integer',
            'deleted_at' => 'immutable_datetime',
        ];
    }

    /**
     * Предмет вопроса.
     *
     * @return BelongsTo<Subject, $this>
     */
    public function subject(): BelongsTo
    {
        return $this->belongsTo(Subject::class);
    }

    /**
     * Тест, к которому относится вопрос.
     *
     * @return BelongsTo<Assessment, $this>
     */
    public function assessment(): BelongsTo
    {
        return $this->belongsTo(Assessment::class);
    }

    /**
     * Ключевые пункты ответа по порядку.
     *
     * @return HasMany<QuestionPoint, $this>
     */
    public function points(): HasMany
    {
        return $this->hasMany(QuestionPoint::class)->orderBy('position');
    }
}

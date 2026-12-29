<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class AttemptMessage extends Model
{
    protected $fillable = [
        'assessment_attempt_id',
        'external_id',
        'sequence',
        'role',
        'message_type',
        'question_external_id',
        'content',
        'content_format',
        'metadata',
    ];

    protected function casts(): array
    {
        return [
            'sequence' => 'integer',
            'metadata' => 'array',
        ];
    }

    /**
     * Попытка, к которой относится сообщение.
     *
     * @return BelongsTo<AssessmentAttempt, $this>
     */
    public function attempt(): BelongsTo
    {
        return $this->belongsTo(AssessmentAttempt::class, 'assessment_attempt_id');
    }
}

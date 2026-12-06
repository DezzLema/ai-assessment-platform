<?php

namespace App\Models;

use App\Models\Concerns\HasExternalId;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Database\Eloquent\Relations\HasMany;

class AssessmentAttempt extends Model
{
    use HasExternalId;

    protected $fillable = [
        'external_id',
        'user_id',
        'subject_id',
        'status',
        'attempt_number',
        'started_at',
        'expires_at',
        'submitted_at',
        'finished_at',
        'completed_at',
        'duration_seconds',
        'earned_points',
        'max_points',
        'percent',
        'grade_code',
        'needs_review',
        'result',
        'settings',
        'source',
    ];

    protected function casts(): array
    {
        return [
            'started_at' => 'immutable_datetime',
            'expires_at' => 'immutable_datetime',
            'submitted_at' => 'immutable_datetime',
            'finished_at' => 'immutable_datetime',
            'completed_at' => 'immutable_datetime',
            'earned_points' => 'float',
            'max_points' => 'float',
            'percent' => 'float',
            'needs_review' => 'boolean',
            'result' => 'array',
            'settings' => 'array',
            'attempt_number' => 'integer',
            'duration_seconds' => 'integer',
        ];
    }

    /**
     * @return BelongsTo<User, $this>
     */
    public function user(): BelongsTo
    {
        return $this->belongsTo(User::class);
    }

    /**
     * @return BelongsTo<Subject, $this>
     */
    public function subject(): BelongsTo
    {
        return $this->belongsTo(Subject::class);
    }

    /**
     * @return HasMany<AttemptMessage, $this>
     */
    public function messages(): HasMany
    {
        return $this->hasMany(AttemptMessage::class)->orderBy('sequence')->orderBy('id');
    }
}

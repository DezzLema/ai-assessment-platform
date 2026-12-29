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
        'assessment_id',
        'status',
        'attempt_number',
        'started_at',
        'expires_at',
        'submitted_at',
        'finished_at',
        'completed_at',
        'questions_count',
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
            'questions_count' => 'integer',
            'duration_seconds' => 'integer',
        ];
    }

    /**
     * Пользователь, который проходит тест.
     *
     * @return BelongsTo<User, $this>
     */
    public function user(): BelongsTo
    {
        return $this->belongsTo(User::class);
    }

    /**
     * Предмет попытки.
     *
     * @return BelongsTo<Subject, $this>
     */
    public function subject(): BelongsTo
    {
        return $this->belongsTo(Subject::class);
    }

    /**
     * Тест, по которому идёт попытка.
     *
     * @return BelongsTo<Assessment, $this>
     */
    public function assessment(): BelongsTo
    {
        return $this->belongsTo(Assessment::class);
    }

    /**
     * Сообщения попытки в порядке добавления.
     *
     * @return HasMany<AttemptMessage, $this>
     */
    public function messages(): HasMany
    {
        return $this->hasMany(AttemptMessage::class)->orderBy('sequence')->orderBy('id');
    }

    public function isInProgress(): bool
    {
        return $this->status === 'in_progress';
    }

    /**
     * Время вышло: сейчас уже позже expires_at.
     */
    public function isExpired(): bool
    {
        return $this->expires_at !== null && $this->expires_at->getTimestamp() <= now()->getTimestamp();
    }

    // Идёт и ещё не просрочена.
    public function isActive(): bool
    {
        return $this->isInProgress() && ! $this->isExpired();
    }

    /**
     * Вопросы попытки по порядку.
     *
     * @return HasMany<AttemptQuestion, $this>
     */
    public function questions(): HasMany
    {
        return $this->hasMany(AttemptQuestion::class)->orderBy('position');
    }
}

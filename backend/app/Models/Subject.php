<?php

namespace App\Models;

use App\Models\Concerns\HasExternalId;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Database\Eloquent\Relations\HasMany;

class Subject extends Model
{
    use HasExternalId;

    protected $fillable = [
        'external_id',
        'assessment_external_id',
        'code',
        'name',
        'description',
        'is_active',
        'max_attempts',
        'status',
        'available_from',
        'available_until',
        'duration_minutes',
        'questions_count',
        'timezone',
        'passing_score',
        'shuffle_questions',
        'show_results_immediately',
        'published_at',
        'created_by',
        'material_path',
        'material_original_name',
        'material_mime_type',
        'material_uploaded_at',
    ];

    protected function casts(): array
    {
        return [
            'is_active' => 'boolean',
            'max_attempts' => 'integer',
            'duration_minutes' => 'integer',
            'questions_count' => 'integer',
            'passing_score' => 'float',
            'shuffle_questions' => 'boolean',
            'show_results_immediately' => 'boolean',
            'available_from' => 'immutable_datetime',
            'available_until' => 'immutable_datetime',
            'published_at' => 'immutable_datetime',
            'deleted_at' => 'immutable_datetime',
            'material_uploaded_at' => 'immutable_datetime',
        ];
    }

    /**
     * @return HasMany<AssessmentAttempt, $this>
     */
    public function attempts(): HasMany
    {
        return $this->hasMany(AssessmentAttempt::class);
    }

    /**
     * @return HasMany<MaterialChunk, $this>
     */
    public function materialChunks(): HasMany
    {
        return $this->hasMany(MaterialChunk::class)
            ->orderBy('chunk_index');
    }

    /**
     * @return HasMany<Question, $this>
     */
    public function questions(): HasMany
    {
        return $this->hasMany(Question::class);
    }

    /**
     * @return HasMany<Material, $this>
     */
    public function materials(): HasMany
    {
        return $this->hasMany(Material::class);
    }

    /**
     * @return BelongsTo<User, $this>
     */
    public function author(): BelongsTo
    {
        return $this->belongsTo(User::class, 'created_by');
    }

    public function assessmentSettings(): array
    {
        return [
            'id' => $this->assessment_external_id,
            'title' => $this->name,
            'description' => $this->description,
            'questionsCount' => (int) $this->questions_count,
            'durationMinutes' => (int) $this->duration_minutes,
            'availableFrom' => $this->available_from?->toIso8601ZuluString(),
            'availableUntil' => $this->available_until?->toIso8601ZuluString(),
            'timezone' => $this->timezone,
            'maxAttempts' => $this->max_attempts,
            'passingScore' => (float) $this->passing_score,
            'shuffleQuestions' => (bool) $this->shuffle_questions,
            'showResultsImmediately' => (bool) $this->show_results_immediately,
            'status' => $this->status,
        ];
    }
}

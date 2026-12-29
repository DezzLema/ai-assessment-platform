<?php

namespace App\Models;

use App\Models\Concerns\HasExternalId;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Database\Eloquent\Relations\HasMany;
use Illuminate\Database\Eloquent\Relations\HasOne;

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

    // Новому предмету сразу создаём тест по умолчанию: старые клиенты
    // присылают только предмет.
    protected static function booted(): void
    {
        static::created(function (self $subject): void {
            if ($subject->assessments()->where('is_default', true)->exists()) {
                return;
            }

            $subject->ensureDefaultAssessment();
        });
    }

    /**
     * Попытки по предмету.
     *
     * @return HasMany<AssessmentAttempt, $this>
     */
    public function attempts(): HasMany
    {
        return $this->hasMany(AssessmentAttempt::class);
    }

    /**
     * Кусочки материалов в порядке появления в файле.
     *
     * @return HasMany<MaterialChunk, $this>
     */
    public function materialChunks(): HasMany
    {
        return $this->hasMany(MaterialChunk::class)
            ->orderBy('chunk_index');
    }

    /**
     * Вопросы предмета.
     *
     * @return HasMany<Question, $this>
     */
    public function questions(): HasMany
    {
        return $this->hasMany(Question::class);
    }

    /**
     * Загруженные материалы.
     *
     * @return HasMany<Material, $this>
     */
    public function materials(): HasMany
    {
        return $this->hasMany(Material::class);
    }

    /**
     * Тесты по предмету.
     *
     * @return HasMany<Assessment, $this>
     */
    public function assessments(): HasMany
    {
        return $this->hasMany(Assessment::class);
    }

    /**
     * Тест по умолчанию.
     *
     * @return HasOne<Assessment, $this>
     */
    public function defaultAssessment(): HasOne
    {
        return $this->hasOne(Assessment::class)->where('is_default', true);
    }

    /**
     * Автор предмета.
     *
     * @return BelongsTo<User, $this>
     */
    public function author(): BelongsTo
    {
        return $this->belongsTo(User::class, 'created_by');
    }

    /**
     * Тест по умолчанию: создаёт его, если теста ещё нет.
     */
    public function ensureDefaultAssessment(array $attributes = []): Assessment
    {
        /** @var Assessment|null $assessment */
        $assessment = $this->assessments()
            ->where('is_default', true)
            ->orderBy('id')
            ->first();

        if ($assessment === null) {
            $payload = array_merge($this->defaultAssessmentAttributes(), $attributes, [
                'is_default' => true,
            ]);

            if ($payload['status'] === Assessment::STATUS_PUBLISHED && empty($payload['published_at'])) {
                $payload['published_at'] = now();
            }

            /** @var Assessment $assessment */
            $assessment = $this->assessments()->create($payload);
        } elseif ($attributes !== []) {
            $assessment->fill($attributes)->save();
        }

        $this->adoptLegacyContent($assessment);

        if ($this->assessment_external_id !== $assessment->external_id) {
            $this->forceFill(['assessment_external_id' => $assessment->external_id])->saveQuietly();
        }

        return $assessment;
    }

    /**
     * Настройки предмета, которые переносятся в тест по умолчанию.
     */
    public function defaultAssessmentAttributes(): array
    {
        return [
            'name' => $this->name ?: 'Тест по предмету',
            'description' => $this->description,
            'code' => $this->code,
            'status' => $this->status ?: Assessment::DEFAULT_STATUS,
            'available_from' => $this->available_from,
            'available_until' => $this->available_until,
            'duration_minutes' => (int) ($this->duration_minutes ?: Assessment::DEFAULT_DURATION_MINUTES),
            'questions_count' => (int) ($this->questions_count ?: Assessment::DEFAULT_QUESTIONS_COUNT),
            'timezone' => $this->timezone ?: Assessment::DEFAULT_TIMEZONE,
            'passing_score' => (float) ($this->passing_score ?? Assessment::DEFAULT_PASSING_SCORE),
            'max_attempts' => $this->max_attempts,
            'shuffle_questions' => (bool) ($this->shuffle_questions ?? true),
            'show_results_immediately' => (bool) ($this->show_results_immediately ?? true),
            'published_at' => $this->published_at,
            'created_by' => $this->created_by,
        ];
    }

    /**
     * Привязывает контент, созданный до появления тестов.
     */
    public function adoptLegacyContent(Assessment $assessment): void
    {
        Question::where('subject_id', $this->id)
            ->whereNull('assessment_id')
            ->update(['assessment_id' => $assessment->id]);

        Material::where('subject_id', $this->id)
            ->whereNull('assessment_id')
            ->update(['assessment_id' => $assessment->id]);

        AssessmentAttempt::where('subject_id', $this->id)
            ->whereNull('assessment_id')
            ->update(['assessment_id' => $assessment->id]);

        GenerationJob::where('subject_id', $this->id)
            ->whereNull('assessment_id')
            ->update(['assessment_id' => $assessment->id]);

        $materialId = null;

        if (! empty($this->material_path)) {
            $materialId = Material::where('subject_id', $this->id)
                ->where('storage_key', $this->material_path)
                ->whereNull('deleted_at')
                ->value('id');
        }

        MaterialChunk::where('subject_id', $this->id)
            ->whereNull('assessment_id')
            ->update([
                'assessment_id' => $assessment->id,
                'material_id' => $materialId,
            ]);
    }

    // Настройки в camelCase, как их ждут клиенты.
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

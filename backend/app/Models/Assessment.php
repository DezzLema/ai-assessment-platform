<?php

namespace App\Models;

use App\Models\Concerns\HasExternalId;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Database\Eloquent\Relations\HasMany;
use Illuminate\Database\Eloquent\SoftDeletes;

/**
 * Тест по предмету. Тестов может быть несколько, но один всегда дефолтный:
 * старые клиенты присылают только subject_id, и сервер подставляет его сам.
 */
class Assessment extends Model
{
    use HasExternalId;
    use SoftDeletes;

    public const STATUS_DRAFT = 'draft';

    public const STATUS_PUBLISHED = 'published';

    public const STATUS_ARCHIVED = 'archived';

    public const DEFAULT_STATUS = self::STATUS_PUBLISHED;

    public const DEFAULT_DURATION_MINUTES = 20;

    public const DEFAULT_QUESTIONS_COUNT = 10;

    public const DEFAULT_TIMEZONE = 'Europe/Moscow';

    public const DEFAULT_PASSING_SCORE = 60;

    protected $fillable = [
        'external_id',
        'subject_id',
        'name',
        'description',
        'is_default',
        'code',
        'status',
        'available_from',
        'available_until',
        'duration_minutes',
        'questions_count',
        'timezone',
        'passing_score',
        'max_attempts',
        'shuffle_questions',
        'show_results_immediately',
        'published_at',
        'created_by',
    ];

    protected function casts(): array
    {
        return [
            'is_default' => 'boolean',
            'duration_minutes' => 'integer',
            'questions_count' => 'integer',
            'max_attempts' => 'integer',
            'passing_score' => 'float',
            'shuffle_questions' => 'boolean',
            'show_results_immediately' => 'boolean',
            'available_from' => 'immutable_datetime',
            'available_until' => 'immutable_datetime',
            'published_at' => 'immutable_datetime',
            'deleted_at' => 'immutable_datetime',
        ];
    }

    /**
     * Предмет теста.
     *
     * @return BelongsTo<Subject, $this>
     */
    public function subject(): BelongsTo
    {
        return $this->belongsTo(Subject::class);
    }

    /**
     * Автор теста.
     *
     * @return BelongsTo<User, $this>
     */
    public function author(): BelongsTo
    {
        return $this->belongsTo(User::class, 'created_by');
    }

    /**
     * Вопросы теста.
     *
     * @return HasMany<Question, $this>
     */
    public function questions(): HasMany
    {
        return $this->hasMany(Question::class);
    }

    /**
     * Материалы теста.
     *
     * @return HasMany<Material, $this>
     */
    public function materials(): HasMany
    {
        return $this->hasMany(Material::class);
    }

    /**
     * Кусочки материалов в порядке появления в файле.
     *
     * @return HasMany<MaterialChunk, $this>
     */
    public function chunks(): HasMany
    {
        return $this->hasMany(MaterialChunk::class)->orderBy('chunk_index');
    }

    /**
     * Попытки по этому тесту.
     *
     * @return HasMany<AssessmentAttempt, $this>
     */
    public function attempts(): HasMany
    {
        return $this->hasMany(AssessmentAttempt::class);
    }

    /**
     * Задачи генерации вопросов.
     *
     * @return HasMany<GenerationJob, $this>
     */
    public function generationJobs(): HasMany
    {
        return $this->hasMany(GenerationJob::class);
    }

    public function isPublished(): bool
    {
        return $this->status === self::STATUS_PUBLISHED;
    }

    // Тест опубликован и предмет не выключен.
    public function isAvailable(): bool
    {
        return $this->isPublished() && $this->subject?->is_active !== false;
    }

    /**
     * Настройки в camelCase, как в ответах API.
     */
    public function settings(): array
    {
        return [
            'id' => $this->external_id,
            'subjectId' => $this->subject?->external_id,
            'name' => $this->name,
            'description' => $this->description,
            'isDefault' => (bool) $this->is_default,
            'code' => $this->code,
            'status' => $this->status,
            'maxAttempts' => $this->max_attempts,
            'availableFrom' => $this->available_from?->toIso8601ZuluString(),
            'availableUntil' => $this->available_until?->toIso8601ZuluString(),
            'durationMinutes' => (int) $this->duration_minutes,
            'questionsCount' => (int) $this->questions_count,
            'timezone' => $this->timezone,
            'passingScore' => (float) $this->passing_score,
            'shuffleQuestions' => (bool) $this->shuffle_questions,
            'showResultsImmediately' => (bool) $this->show_results_immediately,
            'publishedAt' => $this->published_at?->toIso8601ZuluString(),
        ];
    }
}

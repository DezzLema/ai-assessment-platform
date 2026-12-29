<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Support\Str;

/**
 * Задача генерации вопросов. Выполняется в очереди, клиент опрашивает статус.
 */
class GenerationJob extends Model
{
    public const STATUS_QUEUED = 'queued';

    public const STATUS_RUNNING = 'running';

    public const STATUS_DONE = 'done';

    public const STATUS_FAILED = 'failed';

    public const STATUS_CANCELLED = 'cancelled';

    protected $fillable = [
        'external_id',
        'subject_id',
        'assessment_id',
        'user_id',
        'requested',
        'created_count',
        'skipped_count',
        'status',
        'error',
    ];

    protected $casts = [
        'requested' => 'integer',
        'created_count' => 'integer',
        'skipped_count' => 'integer',
    ];

    // external_id нужен клиенту, чтобы опрашивать статус задачи.
    protected static function booted(): void
    {
        static::creating(function (self $job): void {
            if (! $job->external_id) {
                $job->external_id = (string) Str::uuid();
            }
        });
    }

    /**
     * Предмет генерации.
     *
     * @return BelongsTo<Subject, $this>
     */
    public function subject(): BelongsTo
    {
        return $this->belongsTo(Subject::class);
    }

    /**
     * Тест, для которого генерируются вопросы.
     *
     * @return BelongsTo<Assessment, $this>
     */
    public function assessment(): BelongsTo
    {
        return $this->belongsTo(Assessment::class);
    }

    /**
     * Кто запустил генерацию.
     *
     * @return BelongsTo<User, $this>
     */
    public function user(): BelongsTo
    {
        return $this->belongsTo(User::class);
    }

    // Задача уже не выполняется: успех, провал или отмена.
    public function isFinished(): bool
    {
        return in_array($this->status, [self::STATUS_DONE, self::STATUS_FAILED, self::STATUS_CANCELLED], true);
    }
}

<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Support\Str;

/**
 * Фоновая задача генерации вопросов.
 *
 * Вопросы создаются в очереди (`GenerateQuestionsJob`), поэтому экран или
 * приложение можно закрыть: задача продолжит работу, а клиент опрашивает
 * статус и показывает прогресс.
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

    protected static function booted(): void
    {
        static::creating(function (self $job): void {
            if (! $job->external_id) {
                $job->external_id = (string) Str::uuid();
            }
        });
    }

    public function subject(): BelongsTo
    {
        return $this->belongsTo(Subject::class);
    }

    public function assessment(): BelongsTo
    {
        return $this->belongsTo(Assessment::class);
    }

    public function user(): BelongsTo
    {
        return $this->belongsTo(User::class);
    }

    public function isFinished(): bool
    {
        return in_array($this->status, [self::STATUS_DONE, self::STATUS_FAILED, self::STATUS_CANCELLED], true);
    }
}

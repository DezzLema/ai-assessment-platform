<?php

namespace App\Models;

use App\Models\Concerns\HasExternalId;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

/**
 * Вопрос конкретной попытки: снимок формулировки, ключевых пунктов и балла.
 * Статусы: not_answered / answered / skipped.
 */
class AttemptQuestion extends Model
{
    use HasExternalId;

    public const STATUS_NOT_ANSWERED = 'not_answered';

    public const STATUS_ANSWERED = 'answered';

    public const STATUS_SKIPPED = 'skipped';

    public const SOURCE_BANK = 'bank';

    public const SOURCE_GENERATED = 'generated';

    public const SOURCE_CLIENT = 'client';

    protected $fillable = [
        'external_id',
        'assessment_attempt_id',
        'question_id',
        'position',
        'text',
        'points',
        'point_results',
        'max_score',
        'status',
        'answer',
        'score',
        'feedback',
        'answered_at',
        'skipped_at',
        'visited_at',
        'source',
    ];

    protected function casts(): array
    {
        return [
            'position' => 'integer',
            'points' => 'array',
            'point_results' => 'array',
            'max_score' => 'float',
            'score' => 'float',
            'answered_at' => 'immutable_datetime',
            'skipped_at' => 'immutable_datetime',
            'visited_at' => 'immutable_datetime',
        ];
    }

    /**
     * @return BelongsTo<AssessmentAttempt, $this>
     */
    public function attempt(): BelongsTo
    {
        return $this->belongsTo(AssessmentAttempt::class, 'assessment_attempt_id');
    }

    /**
     * @return BelongsTo<Question, $this>
     */
    public function question(): BelongsTo
    {
        return $this->belongsTo(Question::class);
    }

    public function isAnswered(): bool
    {
        return $this->status === self::STATUS_ANSWERED;
    }

    public function isSkipped(): bool
    {
        return $this->status === self::STATUS_SKIPPED;
    }

    public function needsReview(): bool
    {
        return $this->status === self::STATUS_ANSWERED && $this->score === null;
    }

    /**
     * Снимок ключевых пунктов в формате `[{position,text,quote,weight}]`.
     *
     * @return list<array{position:int,text:string,quote:?string,weight:float}>
     */
    public function pointSnapshot(): array
    {
        $points = is_array($this->points) ? $this->points : [];
        $snapshot = [];

        foreach (array_values($points) as $index => $point) {
            if (! is_array($point)) {
                continue;
            }

            $text = trim((string) ($point['text'] ?? ''));

            if ($text === '') {
                continue;
            }

            $snapshot[] = [
                'position' => (int) ($point['position'] ?? $index + 1),
                'text' => $text,
                'quote' => isset($point['quote']) && $point['quote'] !== ''
                    ? (string) $point['quote']
                    : null,
                'weight' => isset($point['weight']) && is_numeric($point['weight'])
                    ? (float) $point['weight']
                    : 1.0,
            ];
        }

        return $snapshot;
    }
}

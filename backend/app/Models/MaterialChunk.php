<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class MaterialChunk extends Model
{
    protected $fillable = [
        'subject_id',
        'chunk_index',
        'text',
        'eligible',
        'skip_reason',
    ];

    protected function casts(): array
    {
        return [
            'chunk_index' => 'integer',
            'eligible' => 'boolean',
        ];
    }

    /**
     * @return BelongsTo<Subject, $this>
     */
    public function subject(): BelongsTo
    {
        return $this->belongsTo(Subject::class);
    }
}
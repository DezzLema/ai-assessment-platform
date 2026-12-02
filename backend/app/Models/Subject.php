<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\HasMany;

class Subject extends Model
{
    protected $fillable = [
        'name',
        'description',
        'is_active',
        'max_attempts',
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
}
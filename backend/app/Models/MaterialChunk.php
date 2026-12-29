<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class MaterialChunk extends Model
{
    protected $fillable = [
        'subject_id',
        'assessment_id',
        'material_id',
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
     * Предмет кусочка.
     *
     * @return BelongsTo<Subject, $this>
     */
    public function subject(): BelongsTo
    {
        return $this->belongsTo(Subject::class);
    }

    /**
     * Тест, к которому относится кусочек.
     *
     * @return BelongsTo<Assessment, $this>
     */
    public function assessment(): BelongsTo
    {
        return $this->belongsTo(Assessment::class);
    }

    /**
     * Исходный материал.
     *
     * @return BelongsTo<Material, $this>
     */
    public function material(): BelongsTo
    {
        return $this->belongsTo(Material::class);
    }
}

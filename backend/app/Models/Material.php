<?php

namespace App\Models;

use App\Models\Concerns\HasExternalId;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Database\Eloquent\Relations\HasMany;

class Material extends Model
{
    use HasExternalId;

    protected $fillable = [
        'external_id',
        'subject_id',
        'assessment_id',
        'uploaded_by',
        'original_name',
        'storage_disk',
        'storage_key',
        'mime_type',
        'size_bytes',
        'checksum_sha256',
        'version',
        'status',
        'error_message',
    ];

    protected function casts(): array
    {
        return [
            'size_bytes' => 'integer',
            'version' => 'integer',
            'deleted_at' => 'immutable_datetime',
        ];
    }

    /**
     * Предмет материала.
     *
     * @return BelongsTo<Subject, $this>
     */
    public function subject(): BelongsTo
    {
        return $this->belongsTo(Subject::class);
    }

    /**
     * Тест, к которому загружен материал.
     *
     * @return BelongsTo<Assessment, $this>
     */
    public function assessment(): BelongsTo
    {
        return $this->belongsTo(Assessment::class);
    }

    /**
     * Кусочки текста, нарезанные из материала.
     *
     * @return HasMany<MaterialChunk, $this>
     */
    public function chunks(): HasMany
    {
        return $this->hasMany(MaterialChunk::class)->orderBy('chunk_index');
    }
}

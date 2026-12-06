<?php

namespace App\Models\Concerns;

use Illuminate\Support\Str;

/**
 * Публичный UUID записи. Именно он используется в API и в мобильном клиенте,
 * чтобы Android мог создавать записи офлайн, а сервер принимал их идемпотентно.
 */
trait HasExternalId
{
    protected static function bootHasExternalId(): void
    {
        static::creating(function (self $model): void {
            if (empty($model->external_id)) {
                $model->external_id = (string) Str::uuid();
            }
        });
    }
}

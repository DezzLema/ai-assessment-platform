<?php

namespace App\Models\Concerns;

use Illuminate\Support\Str;

/**
 * Публичный UUID записи: по нему работают API и мобильный клиент.
 */
trait HasExternalId
{
    // UUID генерируем сами, если клиент его не передал.
    protected static function bootHasExternalId(): void
    {
        static::creating(function (self $model): void {
            if (empty($model->external_id)) {
                $model->external_id = (string) Str::uuid();
            }
        });
    }
}

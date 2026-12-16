<?php

namespace App\Http\Controllers\Concerns;

use App\Models\Assessment;
use App\Models\Subject;

/**
 * Поиск предмета и теста по внешнему UUID или числовому id.
 *
 * Веб-клиент хранит external UUID, старые интеграции — числовые id,
 * поэтому оба маршрута должны принимать оба варианта.
 */
trait ResolvesAssessments
{
    protected function resolveSubject(string $value): Subject
    {
        $value = trim($value);

        $subject = ctype_digit($value)
            ? Subject::query()->whereKey((int) $value)->first()
            : Subject::query()->where('external_id', $value)->first();

        abort_if($subject === null, 404, 'Предмет не найден.');

        return $subject;
    }

    protected function resolveAssessment(string $value): Assessment
    {
        $value = trim($value);

        $assessment = ctype_digit($value)
            ? Assessment::query()->whereKey((int) $value)->first()
            : Assessment::query()->where('external_id', $value)->first();

        abort_if($assessment === null, 404, 'Тест не найден.');

        return $assessment;
    }
}

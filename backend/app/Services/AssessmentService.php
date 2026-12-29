<?php

namespace App\Services;

use App\Models\Assessment;
use App\Models\AssessmentAttempt;
use App\Models\GenerationJob;
use App\Models\Material;
use App\Models\MaterialChunk;
use App\Models\Question;
use App\Models\Subject;
use App\Support\MobilePresenter;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Storage;
use Illuminate\Validation\ValidationException;

/**
 * Логика тестов: валидация, поиск теста по предмету и синхронизация
 * legacy-полей предмета с тестом по умолчанию.
 */
class AssessmentService
{
    /**
     * Правила валидации полей теста.
     *
     * @return array<string, array<int, string>>
     */
    public function rules(bool $creating = true): array
    {
        $nameRule = $creating
            ? ['required', 'string', 'max:255']
            : ['sometimes', 'required', 'string', 'max:255'];

        return [
            'name' => $nameRule,
            'description' => ['sometimes', 'nullable', 'string', 'max:10000'],
            'code' => ['sometimes', 'nullable', 'string', 'max:50'],
            'status' => ['sometimes', 'in:draft,published,archived'],
            'available_from' => ['sometimes', 'nullable', 'date'],
            'available_until' => ['sometimes', 'nullable', 'date'],
            'duration_minutes' => ['sometimes', 'integer', 'min:1', 'max:1440'],
            'questions_count' => ['sometimes', 'integer', 'min:1', 'max:500'],
            'timezone' => ['sometimes', 'string', 'max:64'],
            'passing_score' => ['sometimes', 'numeric', 'min:0', 'max:100'],
            'max_attempts' => ['sometimes', 'nullable', 'integer', 'min:1'],
            'shuffle_questions' => ['sometimes', 'boolean'],
            'show_results_immediately' => ['sometimes', 'boolean'],
            'is_default' => ['sometimes', 'boolean'],
        ];
    }

    /**
     * Создаёт тест у предмета. Дефолтным становится только при is_default.
     */
    public function create(Subject $subject, array $validated, ?int $authorId): Assessment
    {
        $status = $validated['status'] ?? Assessment::DEFAULT_STATUS;
        $isDefault = (bool) ($validated['is_default'] ?? false);

        $payload = array_merge($validated, [
            'status' => $status,
            'published_at' => $validated['published_at']
                ?? ($status === Assessment::STATUS_PUBLISHED ? now() : null),
            'created_by' => $validated['created_by'] ?? $authorId,
            'is_default' => $isDefault,
        ]);

        $assessment = DB::transaction(function () use ($subject, $payload, $isDefault): Assessment {
            if ($isDefault) {
                $this->clearOtherDefaults($subject, null);
            }

            /** @var Assessment $assessment */
            $assessment = $subject->assessments()->create($payload);

            return $assessment;
        });

        if ($assessment->is_default) {
            $this->syncSubject($assessment);
        }

        return $assessment->refresh();
    }

    /**
     * Обновляет тест и выставляет или сбрасывает published_at по статусу.
     */
    public function update(Assessment $assessment, array $validated): Assessment
    {
        if (array_key_exists('status', $validated)) {
            $validated['published_at'] = $validated['status'] === Assessment::STATUS_PUBLISHED
                ? ($assessment->published_at ?? now())
                : null;
        }

        if (array_key_exists('is_default', $validated) && $validated['is_default']) {
            $validated['is_default'] = true;
        }

        DB::transaction(function () use ($assessment, $validated): void {
            if (($validated['is_default'] ?? false) === true) {
                $this->clearOtherDefaults($assessment->subject, $assessment->id);
            }

            $assessment->update($validated);
        });

        $assessment->refresh();

        $this->syncSubject($assessment);

        return $assessment;
    }

    /**
     * Удаляет тест со всем содержимым. Тест по умолчанию удалить нельзя.
     */
    public function delete(Assessment $assessment): void
    {
        if ($assessment->is_default) {
            throw ValidationException::withMessages([
                'assessment' => ['Тест по умолчанию удалить нельзя. Сделайте тестом по умолчанию другой тест, затем удалите этот.'],
            ]);
        }

        DB::transaction(function () use ($assessment): void {
            $id = $assessment->id;

            // Дочерние вопросы и сообщения попытки удалятся каскадом.
            AssessmentAttempt::query()->where('assessment_id', $id)->delete();

            // Вопросы теста вместе с ключевыми пунктами.
            Question::query()->where('assessment_id', $id)->delete();

            // Материалы теста: сначала кусочки и файлы, потом строки.
            MaterialChunk::query()
                ->whereIn('material_id', Material::query()
                    ->select('id')
                    ->where('assessment_id', $id))
                ->delete();

            MaterialChunk::query()->where('assessment_id', $id)->delete();

            foreach (Material::query()->where('assessment_id', $id)->get() as $material) {
                if (is_string($material->storage_key) && $material->storage_key !== '') {
                    Storage::disk($material->storage_disk ?: 'local')->delete($material->storage_key);
                }

                $material->delete();
            }

            GenerationJob::query()->where('assessment_id', $id)->delete();

            $assessment->delete();
        });
    }

    /**
     * Ищет тест по external UUID, без него берёт тест по умолчанию.
     */
    public function resolve(Subject $subject, ?string $externalId = null, string $field = 'assessment_id'): Assessment
    {
        $externalId = trim((string) $externalId);

        if ($externalId === '') {
            return $subject->ensureDefaultAssessment();
        }

        $assessment = $subject->assessments()
            ->where('external_id', $externalId)
            ->first();

        if ($assessment === null) {
            throw ValidationException::withMessages([
                $field => ['Тест не найден у выбранного предмета.'],
            ]);
        }

        return $assessment;
    }

    /**
     * Проверяет, что тест опубликован.
     */
    public function ensureAvailable(Assessment $assessment): void
    {
        if ($assessment->status !== Assessment::STATUS_PUBLISHED) {
            throw ValidationException::withMessages([
                'assessment_id' => ['Тест ещё не опубликован.'],
            ]);
        }
    }

    /**
     * Переносит настройки дефолтного теста в legacy-поля предмета.
     */
    public function syncSubject(Assessment $assessment): void
    {
        if (! $assessment->is_default || $assessment->deleted_at !== null) {
            return;
        }

        $subject = $assessment->subject;

        if ($subject === null) {
            return;
        }

        $attributes = [
            'assessment_external_id' => $assessment->external_id,
            'name' => $assessment->name ?: $subject->name,
            'description' => $assessment->description,
            'status' => $assessment->status,
            'available_from' => $assessment->available_from,
            'available_until' => $assessment->available_until,
            'duration_minutes' => $assessment->duration_minutes,
            'questions_count' => $assessment->questions_count,
            'timezone' => $assessment->timezone,
            'passing_score' => $assessment->passing_score,
            'max_attempts' => $assessment->max_attempts,
            'shuffle_questions' => $assessment->shuffle_questions,
            'show_results_immediately' => $assessment->show_results_immediately,
            'published_at' => $assessment->published_at,
        ];

        // Код предмета уникален, поэтому переносим только свободный.
        if ($assessment->code !== null && $assessment->code !== $subject->code) {
            $taken = Subject::query()
                ->where('code', $assessment->code)
                ->whereKeyNot($subject->id)
                ->exists();

            if (! $taken) {
                $attributes['code'] = $assessment->code;
            }
        }

        $subject->forceFill($attributes)->saveQuietly();
    }

    /**
     * Тесты предмета с числом вопросов и материалов.
     *
     * @return array<int, array<string, mixed>>
     */
    public function listFor(Subject $subject): array
    {
        $subject->ensureDefaultAssessment();

        return $subject->assessments()
            ->withCount([
                'questions as bank_questions_total' => fn ($query) => $query->whereNull('deleted_at'),
                'materials as bank_materials_total' => fn ($query) => $query->whereNull('deleted_at'),
            ])
            ->orderByDesc('is_default')
            ->orderBy('id')
            ->get()
            ->map(fn (Assessment $assessment): array => MobilePresenter::assessment($assessment))
            ->all();
    }

    /**
     * Обратная синхронизация: правки полей предмета переносятся в тест.
     *
     * @param  array<string, mixed>  $changes
     */
    public function syncDefaultFromSubject(Subject $subject, array $changes): void
    {
        $allowed = [
            'name',
            'description',
            'code',
            'status',
            'available_from',
            'available_until',
            'duration_minutes',
            'questions_count',
            'timezone',
            'passing_score',
            'max_attempts',
            'shuffle_questions',
            'show_results_immediately',
            'published_at',
        ];

        $payload = array_intersect_key($changes, array_flip($allowed));
        $assessment = $subject->ensureDefaultAssessment();

        if ($payload === []) {
            return;
        }

        $assessment->update($payload);
    }

    /**
     * Переносит external_id, присланный старым клиентом, на тест по умолчанию.
     */
    public function adoptExternalId(Subject $subject, string $externalId): Assessment
    {
        $externalId = trim($externalId);
        $assessment = $subject->ensureDefaultAssessment();

        if ($externalId === '' || $assessment->external_id === $externalId) {
            return $assessment;
        }

        $taken = Assessment::query()
            ->where('external_id', $externalId)
            ->whereKeyNot($assessment->id)
            ->exists();

        if ($taken) {
            throw ValidationException::withMessages([
                'assessment_id' => ['Тест с таким идентификатором уже существует.'],
            ]);
        }

        $assessment->forceFill(['external_id' => $externalId])->save();
        $subject->forceFill(['assessment_external_id' => $externalId])->saveQuietly();

        return $assessment->refresh();
    }

    // Снимает флаг is_default с остальных тестов предмета.
    private function clearOtherDefaults(Subject $subject, ?int $exceptId): void
    {
        $subject->assessments()
            ->where('is_default', true)
            ->when($exceptId !== null, fn ($query) => $query->whereKeyNot($exceptId))
            ->update(['is_default' => false]);
    }
}

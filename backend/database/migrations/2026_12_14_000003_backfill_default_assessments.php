<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Str;

/**
 * Переносит настройки проведения из предметов в тесты по умолчанию.
 *
 * У каждого предмета появляется ровно один тест `is_default = true` с копией
 * прежних настроек (`duration_minutes`, `questions_count`, ...), а уже
 * существующий контент (вопросы, материалы, фрагменты, попытки, задачи
 * генерации) привязывается к этому тесту. Так после миграции поведение
 * платформы не меняется: старые клиенты продолжают работать с «тестом
 * предмета», просто теперь он явно существует.
 */
return new class extends Migration
{
    public function up(): void
    {
        DB::table('subjects')
            ->orderBy('id')
            ->chunkById(100, function ($subjects): void {
                foreach ($subjects as $subject) {
                    $assessment = DB::table('assessments')
                        ->where('subject_id', $subject->id)
                        ->where('is_default', true)
                        ->whereNull('deleted_at')
                        ->first();

                    if ($assessment === null) {
                        $externalId = (string) Str::uuid();
                        $status = $subject->status ?: 'published';
                        $now = now();

                        $assessmentId = DB::table('assessments')->insertGetId([
                            'external_id' => $externalId,
                            'subject_id' => $subject->id,
                            'name' => $subject->name,
                            'description' => $subject->description,
                            'is_default' => true,
                            'code' => $subject->code,
                            'status' => $status,
                            'available_from' => $subject->available_from,
                            'available_until' => $subject->available_until,
                            'duration_minutes' => (int) ($subject->duration_minutes ?: 20),
                            'questions_count' => (int) ($subject->questions_count ?: 10),
                            'timezone' => $subject->timezone ?: 'Europe/Moscow',
                            'passing_score' => $subject->passing_score ?? 60,
                            'max_attempts' => $subject->max_attempts,
                            'shuffle_questions' => (bool) ($subject->shuffle_questions ?? true),
                            'show_results_immediately' => (bool) ($subject->show_results_immediately ?? true),
                            'published_at' => $subject->published_at
                                ?? ($status === 'published' ? $now : null),
                            'created_by' => $subject->created_by,
                            'created_at' => $now,
                            'updated_at' => $now,
                        ]);
                    } else {
                        $externalId = $assessment->external_id;
                        $assessmentId = $assessment->id;
                    }

                    DB::table('subjects')
                        ->where('id', $subject->id)
                        ->update(['assessment_external_id' => $externalId]);

                    foreach (['questions', 'materials', 'assessment_attempts', 'generation_jobs'] as $tableName) {
                        DB::table($tableName)
                            ->where('subject_id', $subject->id)
                            ->whereNull('assessment_id')
                            ->update(['assessment_id' => $assessmentId]);
                    }

                    // Фрагменты принадлежат конкретному файлу: ищем материал,
                    // который сейчас считается «текущим материалом предмета».
                    $material = null;

                    if (! empty($subject->material_path)) {
                        $material = DB::table('materials')
                            ->where('subject_id', $subject->id)
                            ->where('storage_key', $subject->material_path)
                            ->whereNull('deleted_at')
                            ->first();
                    }

                    DB::table('material_chunks')
                        ->where('subject_id', $subject->id)
                        ->whereNull('assessment_id')
                        ->update([
                            'assessment_id' => $material->assessment_id ?? $assessmentId,
                            'material_id' => $material->id ?? null,
                        ]);
                }
            });
    }

    public function down(): void
    {
        DB::table('material_chunks')->update(['material_id' => null]);

        foreach (['questions', 'materials', 'assessment_attempts', 'generation_jobs', 'material_chunks'] as $tableName) {
            DB::table($tableName)->update(['assessment_id' => null]);
        }

        DB::table('subjects')->update(['assessment_external_id' => null]);

        DB::table('assessments')->where('is_default', true)->delete();
    }
};

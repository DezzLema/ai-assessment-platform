<?php

namespace App\Jobs;

use App\Models\Assessment;
use App\Models\Material;
use App\Models\MaterialChunk;
use App\Models\Subject;
use App\Services\AiAgentClient;
use Illuminate\Contracts\Queue\ShouldQueue;
use Illuminate\Foundation\Queue\Queueable;
use Illuminate\Support\Facades\Storage;
use Throwable;

/**
 * Нарезка загруженного материала на фрагменты для ИИ.
 *
 * Выполняется в очереди: большие PDF обрабатываются десятки секунд, и
 * синхронный ответ обрывался у Android по read-timeout (45 с) — приложение
 * показывало «нет подключения к серверу», хотя файл уже был принят.
 */
class PrepareMaterialJob implements ShouldQueue
{
    use Queueable;

    public int $timeout = 1800;

    public function __construct(
        public int $materialId,
        public int $subjectId,
        public int $assessmentId
    ) {
    }

    public function handle(AiAgentClient $aiAgent): void
    {
        if (! (bool) config('mobile.prepare_materials_with_ai', false)) {
            return;
        }

        $material = Material::find($this->materialId);
        $subject = Subject::find($this->subjectId);
        $assessment = Assessment::find($this->assessmentId);

        if ($material === null || $subject === null || $assessment === null) {
            return;
        }

        try {
            $contents = Storage::disk($material->storage_disk)->get($material->storage_key);

            if (! is_string($contents)) {
                return;
            }

            $prepared = $aiAgent->prepareMaterial($contents, $material->original_name);
            $chunks = $prepared['data']['chunks'] ?? null;

            if (! is_array($chunks)) {
                return;
            }

            MaterialChunk::where('material_id', $material->id)
                ->orWhere(function ($query) use ($subject, $assessment): void {
                    $query->where('subject_id', $subject->id)
                        ->where('assessment_id', $assessment->id)
                        ->whereNull('material_id');
                })
                ->delete();

            foreach ($chunks as $index => $chunk) {
                MaterialChunk::create([
                    'subject_id' => $subject->id,
                    'assessment_id' => $assessment->id,
                    'material_id' => $material->id,
                    'chunk_index' => (int) ($chunk['index'] ?? $index),
                    'text' => (string) ($chunk['text'] ?? ''),
                    'eligible' => (bool) ($chunk['eligible'] ?? false),
                    'skip_reason' => $chunk['skip_reason'] ?? null,
                ]);
            }

            $material->forceFill(['status' => 'ready'])->save();
        } catch (Throwable $exception) {
            $material->forceFill([
                'status' => 'uploaded',
                'error_message' => mb_substr($exception->getMessage(), 0, 1000),
            ])->save();
        }
    }
}

<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Concerns\EnsuresRoles;
use App\Http\Controllers\Controller;
use App\Models\Material;
use App\Models\MaterialChunk;
use App\Models\Subject;
use App\Services\AiAgentClient;
use App\Services\AssessmentService;
use App\Support\AuditLogger;
use App\Support\MobilePresenter;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Storage;
use Illuminate\Support\Str;
use Illuminate\Validation\ValidationException;
use RuntimeException;
use UnexpectedValueException;

/**
 * Предметы для веб-админки: список, правка, материал и удаление.
 */
class SubjectController extends Controller
{
    use EnsuresRoles;

    // Список предметов с тестами.
    public function index(Request $request, AssessmentService $assessments): JsonResponse
    {
        $this->ensureManager($request);

        $subjects = Subject::query()
            ->whereNull('deleted_at')
            ->withCount([
                'questions as questions_total' => fn ($query) => $query->whereNull('deleted_at'),
            ])
            ->orderBy('name')
            ->get();

        return response()->json([
            'data' => $subjects
                ->map(fn (Subject $subject): array => $this->presentSubject($subject, $assessments))
                ->all(),
        ]);
    }

    // Создаёт предмет и его тест по умолчанию.
    public function store(Request $request): JsonResponse
    {
        $this->ensureAdmin($request);

        $validated = $request->validate([
            'name' => ['required', 'string', 'max:255'],
            'description' => ['nullable', 'string', 'max:10000'],
            'is_active' => ['sometimes', 'boolean'],
            'max_attempts' => ['nullable', 'integer', 'min:1'],
            'code' => ['nullable', 'string', 'max:50'],
            'status' => ['sometimes', 'in:draft,published,archived'],
            'available_from' => ['nullable', 'date'],
            'available_until' => ['nullable', 'date'],
            'duration_minutes' => ['sometimes', 'integer', 'min:1', 'max:1440'],
            'questions_count' => ['sometimes', 'integer', 'min:1', 'max:500'],
            'timezone' => ['sometimes', 'string', 'max:64'],
            'passing_score' => ['sometimes', 'numeric', 'min:0', 'max:100'],
            'shuffle_questions' => ['sometimes', 'boolean'],
            'show_results_immediately' => ['sometimes', 'boolean'],
        ]);

        $validated['published_at'] = ($validated['status'] ?? 'published') === 'published'
            ? now()
            : null;

        $subject = Subject::create($validated);
        $subject->ensureDefaultAssessment();

        return response()->json(['data' => $subject], 201);
    }

    // Обновляет предмет и его тест по умолчанию.
    public function update(
        Request $request,
        Subject $subject,
        AssessmentService $assessments
    ): JsonResponse {
        $this->ensureManager($request);

        $validated = $request->validate([
            'name' => ['sometimes', 'required', 'string', 'max:255'],
            'description' => ['sometimes', 'nullable', 'string', 'max:10000'],
            'is_active' => ['sometimes', 'boolean'],
            'max_attempts' => ['sometimes', 'nullable', 'integer', 'min:1'],
            'code' => ['sometimes', 'nullable', 'string', 'max:50'],
            'status' => ['sometimes', 'in:draft,published,archived'],
            'available_from' => ['sometimes', 'nullable', 'date'],
            'available_until' => ['sometimes', 'nullable', 'date'],
            'duration_minutes' => ['sometimes', 'integer', 'min:1', 'max:1440'],
            'questions_count' => ['sometimes', 'integer', 'min:1', 'max:500'],
            'timezone' => ['sometimes', 'string', 'max:64'],
            'passing_score' => ['sometimes', 'numeric', 'min:0', 'max:100'],
            'shuffle_questions' => ['sometimes', 'boolean'],
            'show_results_immediately' => ['sometimes', 'boolean'],
        ]);

        if ($validated === []) {
            throw ValidationException::withMessages([
                'subject' => ['Укажите хотя бы одно поле для изменения.'],
            ]);
        }

        if (array_key_exists('status', $validated)) {
            $validated['published_at'] = $validated['status'] === 'published'
                ? ($subject->published_at ?? now())
                : null;
        }

        $subject->update($validated);

        // В веб-админке предмет и его тест — одна сущность, поэтому правки
        // переносим и в тест.
        $assessments->syncDefaultFromSubject($subject, $validated);

        return response()->json(['data' => $subject->refresh()]);
    }

    // Удаляет материал предмета вместе с его фрагментами.
    public function destroyMaterial(Request $request, Subject $subject, AuditLogger $audit): JsonResponse
    {
        $this->ensureManager($request);

        $assessment = $subject->ensureDefaultAssessment();
        $path = $subject->material_path;

        if ($path) {
            $material = Material::query()
                ->where('subject_id', $subject->id)
                ->where('storage_key', $path)
                ->whereNull('deleted_at')
                ->first();

            Material::where('subject_id', $subject->id)
                ->where('storage_key', $path)
                ->update(['deleted_at' => now()]);

            MaterialChunk::query()
                ->where('subject_id', $subject->id)
                ->where(function ($query) use ($material, $assessment): void {
                    if ($material !== null) {
                        $query->where('material_id', $material->id);
                    } else {
                        $query->where('assessment_id', $assessment->id)
                            ->whereNull('material_id');
                    }
                })
                ->delete();

            Storage::disk('local')->delete($path);
        }

        $subject->forceFill([
            'material_path' => null,
            'material_original_name' => null,
            'material_mime_type' => null,
            'material_uploaded_at' => null,
        ])->save();

        $audit->log(
            $request->user(),
            'admin.subject.material_deleted',
            'subject',
            $subject->external_id,
            null,
            null,
            $request
        );

        return response()->json(['data' => MobilePresenter::subject($subject)]);
    }

    // Загружает материал, режет его через ai-agent и пишет фрагменты.
    public function uploadMaterial(
        Request $request,
        Subject $subject,
        AiAgentClient $aiAgent
    ): JsonResponse {
        $this->ensureManager($request);

        $validated = $request->validate([
            'material' => [
                'required',
                'file',
                'mimes:pdf,txt,md,doc,docx',
                'max:51200',
            ],
        ]);

        $file = $validated['material'];
        $oldPath = $subject->material_path;
        $newPath = $file->store("materials/{$subject->id}", 'local');

        if ($newPath === false) {
            throw new RuntimeException('Не удалось сохранить загруженный материал.');
        }

        $checksum = hash_file('sha256', $file->getRealPath());

        if (! is_string($checksum)) {
            $checksum = hash('sha256', (string) file_get_contents($file->getRealPath()));
        }

        try {
            $contents = Storage::disk('local')->get($newPath);

            if (! is_string($contents)) {
                throw new RuntimeException('Не удалось прочитать загруженный материал.');
            }

            $prepared = $aiAgent->prepareMaterial(
                $contents,
                $file->getClientOriginalName()
            );

            $chunks = $prepared['data']['chunks'] ?? null;

            if (! is_array($chunks)) {
                throw new UnexpectedValueException(
                    'ИИ-сервис вернул подготовленные фрагменты в неизвестном формате.'
                );
            }

            $chunkRows = [];

            foreach ($chunks as $chunk) {
                if (
                    ! is_array($chunk)
                    || ! isset($chunk['index'], $chunk['text'])
                    || ! is_numeric($chunk['index'])
                    || ! is_string($chunk['text'])
                    || ! array_key_exists('eligible', $chunk)
                ) {
                    throw new UnexpectedValueException(
                        'ИИ-сервис вернул некорректный фрагмент материала.'
                    );
                }

                $chunkRows[] = [
                    'chunk_index' => (int) $chunk['index'],
                    'text' => $chunk['text'],
                    'eligible' => (bool) $chunk['eligible'],
                    'skip_reason' => isset($chunk['skip_reason'])
                        ? (string) $chunk['skip_reason']
                        : null,
                ];
            }

            $assessment = $subject->ensureDefaultAssessment();

            DB::transaction(function () use (
                $request,
                $subject,
                $assessment,
                $file,
                $newPath,
                $oldPath,
                $chunkRows,
                $checksum
            ): void {
                // Материал из админки должен быть виден мобильным клиентам,
                // поэтому пишем и в materials, и в поля предмета.
                $material = $oldPath === null
                    ? null
                    : Material::query()
                        ->where('subject_id', $subject->id)
                        ->where('storage_key', $oldPath)
                        ->whereNull('deleted_at')
                        ->first();

                $material ??= new Material;

                // Перезаливаемый материал принадлежит тесту по умолчанию,
                // чужие фрагменты не трогаем.
                MaterialChunk::query()
                    ->where('subject_id', $subject->id)
                    ->where(function ($query) use ($material, $assessment): void {
                        if ($material->exists) {
                            $query->where('material_id', $material->id);
                        } else {
                            $query->where('assessment_id', $assessment->id)
                                ->whereNull('material_id');
                        }
                    })
                    ->delete();

                $material->forceFill([
                    'external_id' => $material->external_id ?: (string) Str::uuid(),
                    'subject_id' => $subject->id,
                    'assessment_id' => $assessment->id,
                    'uploaded_by' => $request->user()?->id,
                    'original_name' => $file->getClientOriginalName(),
                    'storage_disk' => 'local',
                    'storage_key' => $newPath,
                    'mime_type' => $file->getMimeType() ?: 'application/octet-stream',
                    'size_bytes' => $file->getSize(),
                    'checksum_sha256' => $checksum,
                    'version' => $material->exists ? ((int) $material->version) + 1 : 1,
                    'status' => $chunkRows === [] ? 'uploaded' : 'ready',
                    'error_message' => null,
                ])->save();

                if ($chunkRows !== []) {
                    $material->chunks()->createMany(array_map(
                        fn (array $row): array => $row + [
                            'subject_id' => $subject->id,
                            'assessment_id' => $assessment->id,
                        ],
                        $chunkRows
                    ));
                }

                // Записи без файлов не должны светиться в списках.
                Material::query()
                    ->where('subject_id', $subject->id)
                    ->where('id', '!=', $material->id)
                    ->whereNull('deleted_at')
                    ->get()
                    ->each(function (Material $other): void {
                        if (! Storage::disk($other->storage_disk)->exists($other->storage_key)) {
                            $other->forceFill([
                                'status' => 'deleted',
                                'deleted_at' => now(),
                            ])->save();
                        }
                    });

                $subject->forceFill([
                    'material_path' => $newPath,
                    'material_original_name' => $file->getClientOriginalName(),
                    'material_mime_type' => $file->getMimeType(),
                    'material_uploaded_at' => now(),
                ])->save();
            });
        } catch (\Throwable $exception) {
            Storage::disk('local')->delete($newPath);

            throw $exception;
        }

        if ($oldPath && $oldPath !== $newPath) {
            Storage::disk('local')->delete($oldPath);
        }

        return response()->json([
            'data' => [
                'subject_id' => $subject->id,
                'material_original_name' => $subject->material_original_name,
                'material_mime_type' => $subject->material_mime_type,
                'material_uploaded_at' => $subject->material_uploaded_at,
                'summary' => $prepared['data']['summary'] ?? null,
                'chunks_count' => count($chunkRows),
            ],
        ], 201);
    }

    // Удаляет предмет или отправляет его в архив, если есть попытки.
    public function destroy(Request $request, Subject $subject, AuditLogger $audit): JsonResponse
    {
        $this->ensureAdmin($request);

        $before = ['title' => $subject->name];

        if ($subject->attempts()->exists()) {
            // Историю попыток терять нельзя: предмет уходит в архив.
            $subject->forceFill([
                'is_active' => false,
                'status' => 'archived',
                'deleted_at' => now(),
            ])->save();

            $message = 'Предмет отправлен в архив: у него есть попытки.';
            $archived = true;
        } else {
            if ($subject->material_path) {
                Storage::disk('local')->delete($subject->material_path);
            }

            $subject->delete();

            $message = 'Предмет удалён.';
            $archived = false;
        }

        $audit->log(
            $request->user(),
            'admin.subject.deleted',
            'subject',
            $subject->external_id,
            $before,
            ['archived' => $archived],
            $request
        );

        return response()->json([
            'message' => $message,
            'archived' => $archived,
        ]);
    }

    /**
     * Предмет вместе с его тестами.
     *
     * @return array<string, mixed>
     */
    private function presentSubject(Subject $subject, AssessmentService $assessments): array
    {
        $list = $assessments->listFor($subject);

        $defaultId = null;

        foreach ($list as $assessment) {
            if (($assessment['isDefault'] ?? false) === true) {
                $defaultId = $assessment['id'];

                break;
            }
        }

        return array_merge($subject->toArray(), [
            'assessments' => $list,
            'defaultAssessmentId' => $defaultId,
        ]);
    }
}

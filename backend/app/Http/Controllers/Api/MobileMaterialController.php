<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Concerns\EnsuresRoles;
use App\Http\Controllers\Controller;
use App\Models\Material;
use App\Models\MaterialChunk;
use App\Models\Subject;
use App\Models\User;
use App\Services\AiAgentClient;
use App\Support\AuditLogger;
use App\Support\MobilePresenter;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Http\UploadedFile;
use Illuminate\Support\Facades\Storage;
use Illuminate\Support\Str;
use Illuminate\Validation\ValidationException;
use Throwable;

class MobileMaterialController extends Controller
{
    use EnsuresRoles;

    public function index(Request $request, string $subjectExternalId): JsonResponse
    {
        $this->ensureManager($request);

        $subject = $this->resolveSubject($subjectExternalId);

        return response()->json([
            'data' => $subject->materials()
                ->whereNull('deleted_at')
                ->orderBy('id')
                ->get()
                ->map(fn (Material $material): array => MobilePresenter::material($material))
                ->all(),
            'meta' => $this->meta($subject),
        ]);
    }

    /**
     * Материалы предмета для любого авторизованного клиента (Android, iOS).
     * Студент видит материалы только опубликованного и активного предмета;
     * менеджер — любые, включая черновики.
     */
    public function indexForSubject(Request $request, string $subjectExternalId): JsonResponse
    {
        $subject = $this->resolveSubject($subjectExternalId);

        if (! $request->user()?->isManager()) {
            abort_unless($subject->is_active && $subject->status === 'published', 404);
        }

        return response()->json([
            'data' => $subject->materials()
                ->whereNull('deleted_at')
                ->orderBy('id')
                ->get()
                ->map(fn (Material $material): array => MobilePresenter::material($material))
                ->all(),
            'meta' => $this->meta($subject),
        ]);
    }

    /**
     * Веб-каталог отдаёт числовые id, мобильные клиенты — UUID. Принимаем оба,
     * чтобы один и тот же материал открывался и в вебе, и в приложении.
     */
    /**
     * Сколько фрагментов материала доступно генерации — видно в вебе и Android.
     *
     * @return array{chunksCount:int, materialsCount:int}
     */
    private function meta(Subject $subject): array
    {
        return [
            'chunksCount' => $subject->materialChunks()->where('eligible', true)->count(),
            'materialsCount' => $subject->materials()->whereNull('deleted_at')->count(),
        ];
    }

    private function resolveSubject(string $key): Subject
    {
        $query = Subject::query()->whereNull('deleted_at');

        if (ctype_digit($key)) {
            $query->whereKey((int) $key);
        } else {
            $query->where('external_id', $key);
        }

        return $query->firstOrFail();
    }

    public function store(
        Request $request,
        string $subjectExternalId,
        AuditLogger $audit,
        AiAgentClient $aiAgent
    ): JsonResponse {
        $this->ensureManager($request);

        $subject = $this->resolveSubject($subjectExternalId);

        $validated = $request->validate([
            'id' => ['nullable', 'uuid'],
            'file' => [
                'required',
                'file',
                'max:'.(int) config('mobile.material_max_kb', 51200),
                'mimetypes:'.implode(',', (array) config('mobile.allowed_material_mimes', [])),
            ],
            'checksum_sha256' => ['nullable', 'string', 'size:64'],
        ]);

        /** @var UploadedFile $file */
        $file = $validated['file'];
        $checksum = hash_file('sha256', $file->getRealPath());

        if (
            isset($validated['checksum_sha256'])
            && ! hash_equals($checksum, strtolower($validated['checksum_sha256']))
        ) {
            throw ValidationException::withMessages([
                'file' => ['Контрольная сумма файла не совпадает.'],
            ]);
        }

        $material = isset($validated['id'])
            ? Material::where('external_id', $validated['id'])->first()
            : null;

        $material ??= new Material;
        $oldKey = $material->exists ? $material->storage_key : null;
        $materialExternalId = $validated['id']
            ?? $material->external_id
            ?? (string) Str::uuid();

        $safeName = preg_replace('/[^\p{L}\p{N}._-]+/u', '_', $file->getClientOriginalName()) ?: 'material';
        $storageKey = sprintf(
            'materials/%s/%s_%s',
            $subject->external_id,
            $materialExternalId,
            $safeName
        );

        $path = $file->storeAs(dirname($storageKey), basename($storageKey), 'local');

        if ($path === false) {
            return response()->json([
                'code' => 'storage_failed',
                'message' => 'Не удалось сохранить файл.',
                'details' => null,
            ], 500);
        }

        $material->forceFill([
            'external_id' => $materialExternalId,
            'subject_id' => $subject->id,
            'uploaded_by' => $request->user()?->id,
            'original_name' => $file->getClientOriginalName(),
            'storage_disk' => 'local',
            'storage_key' => $path,
            'mime_type' => $file->getMimeType() ?: 'application/octet-stream',
            'size_bytes' => $file->getSize(),
            'checksum_sha256' => $checksum,
            'version' => $material->exists ? $material->version + 1 : 1,
            'status' => 'uploaded',
            'error_message' => null,
        ])->save();

        if ($oldKey !== null && $oldKey !== $path) {
            Storage::disk('local')->delete($oldKey);
        }

        $this->prepareChunks($material, $aiAgent, $subject);

        /*
         * Держим «текущий материал предмета» в синхроне: веб-админка читает
         * эти поля, а мобильные клиенты — таблицу `materials`. Оба пути записи
         * обновляют обе стороны, поэтому файл, загруженный с телефона, виден
         * в вебе и наоборот.
         */
        $subject->forceFill([
            'material_path' => $path,
            'material_original_name' => $material->original_name,
            'material_mime_type' => $material->mime_type,
            'material_uploaded_at' => now(),
        ])->save();

        $audit->log(
            $request->user(),
            'mobile.material.uploaded',
            'material',
            $material->external_id,
            null,
            ['subject' => $subject->external_id, 'name' => $material->original_name],
            $request
        );

        return response()->json(['data' => MobilePresenter::material($material->refresh())], 201);
    }

    public function destroy(
        Request $request,
        string $materialExternalId,
        AuditLogger $audit
    ): JsonResponse {
        $this->ensureManager($request);

        $material = Material::where('external_id', $materialExternalId)->firstOrFail();

        Storage::disk($material->storage_disk)->delete($material->storage_key);
        $material->forceFill(['deleted_at' => now(), 'status' => 'deleted'])->save();

        $audit->log(
            $request->user(),
            'mobile.material.deleted',
            'material',
            $materialExternalId,
            ['name' => $material->original_name],
            null,
            $request
        );

        return response()->json(['message' => 'Материал удалён.']);
    }

    public function download(Request $request, string $materialExternalId)
    {
        /** @var User|null $user */
        $user = $request->user();

        abort_unless($user !== null, 401);

        $material = Material::where('external_id', $materialExternalId)
            ->whereNull('deleted_at')
            ->firstOrFail();

        /*
         * Студенту доступны только материалы опубликованных и активных
         * предметов (docs/exam-flow.md §5.4, §6). Менеджер видит черновики.
         */
        if (! $user->isManager()) {
            $subject = $material->subject;

            abort_unless(
                $subject !== null
                && $subject->deleted_at === null
                && $subject->is_active
                && $subject->status === 'published',
                404
            );
        }

        abort_unless(
            Storage::disk($material->storage_disk)->exists($material->storage_key),
            404
        );

        return Storage::disk($material->storage_disk)->download(
            $material->storage_key,
            $material->original_name
        );
    }

    /**
     * Нарезка материала для серверного ИИ-сервиса. Ошибка ИИ не должна
     * ломать загрузку: материал сохраняется, повторная обработка — отдельно.
     */
    private function prepareChunks(Material $material, AiAgentClient $aiAgent, Subject $subject): void
    {
        if (! (bool) config('mobile.prepare_materials_with_ai', false)) {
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

            MaterialChunk::where('subject_id', $subject->id)->delete();

            foreach ($chunks as $index => $chunk) {
                MaterialChunk::create([
                    'subject_id' => $subject->id,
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

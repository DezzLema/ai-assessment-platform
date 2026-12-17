<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Concerns\EnsuresRoles;
use App\Http\Controllers\Concerns\ResolvesAssessments;
use App\Http\Controllers\Controller;
use App\Models\Assessment;
use App\Services\AssessmentService;
use App\Support\MobilePresenter;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Validation\ValidationException;

/**
 * CRUD тестов (assessments) для веб-админки.
 *
 * `/admin/subjects/{subject}` и `/admin/assessments/{assessment}` принимают
 * и числовой id, и external UUID — веб-клиент хранит только uuid.
 */
class AdminAssessmentController extends Controller
{
    use EnsuresRoles;
    use ResolvesAssessments;

    public function index(Request $request, string $subject, AssessmentService $assessments): JsonResponse
    {
        $this->ensureManager($request);

        $model = $this->resolveSubject($subject);

        return response()->json(['data' => $assessments->listFor($model)]);
    }

    public function store(
        Request $request,
        string $subject,
        AssessmentService $assessments
    ): JsonResponse {
        $this->ensureManager($request);

        $model = $this->resolveSubject($subject);
        $validated = $request->validate($assessments->rules(true));

        $assessment = $assessments->create($model, $validated, $request->user()?->id);

        return response()->json(['data' => MobilePresenter::assessment($assessment)], 201);
    }

    public function update(
        Request $request,
        string $assessment,
        AssessmentService $assessments
    ): JsonResponse {
        $this->ensureManager($request);

        $model = $this->resolveAssessment($assessment);
        $validated = $request->validate($assessments->rules(false));

        if ($validated === []) {
            throw ValidationException::withMessages([
                'assessment' => ['Укажите хотя бы одно поле для изменения.'],
            ]);
        }

        $model = $assessments->update($model, $validated);

        return response()->json(['data' => MobilePresenter::assessment($model)]);
    }

    public function destroy(
        Request $request,
        string $assessment,
        AssessmentService $assessments
    ): JsonResponse {
        $this->ensureManager($request);

        $model = $this->resolveAssessment($assessment);

        /*
         * У теста уже есть попытки — удалять его нельзя: результаты и история
         * студентов должны сохраниться. Вместо удаления переводим тест в архив:
         * он пропадает из каталога студентов, но остаётся в админке с пометкой.
         */
        if (! $model->is_default && $model->attempts()->exists()) {
            $model->forceFill([
                'status' => Assessment::STATUS_ARCHIVED,
                'published_at' => null,
            ])->save();

            return response()->json([
                'message' => 'У теста есть попытки, поэтому он отправлен в архив — результаты студентов сохранены.',
                'archived' => true,
                'data' => MobilePresenter::assessment($model),
            ]);
        }

        // Тест по умолчанию удалять нельзя — сервис вернёт 422 с объяснением.
        $assessments->delete($model);

        return response()->json(['message' => 'Тест удалён.', 'archived' => false]);
    }

}

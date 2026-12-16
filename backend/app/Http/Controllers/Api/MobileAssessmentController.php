<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Concerns\EnsuresRoles;
use App\Http\Controllers\Concerns\ResolvesAssessments;
use App\Http\Controllers\Controller;
use App\Services\AssessmentService;
use App\Support\MobilePresenter;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Validation\ValidationException;

/**
 * CRUD тестов для мобильной админки (`/api/mobile/admin`).
 *
 * Пути принимают external UUID предмета/теста; числовой id тоже
 * поддерживается ради совместимости с веб-клиентом.
 */
class MobileAssessmentController extends Controller
{
    use EnsuresRoles;
    use ResolvesAssessments;

    public function index(Request $request, string $externalId, AssessmentService $assessments): JsonResponse
    {
        $this->ensureManager($request);

        $subject = $this->resolveSubject($externalId);

        return response()->json(['data' => $assessments->listFor($subject)]);
    }

    public function store(
        Request $request,
        string $externalId,
        AssessmentService $assessments
    ): JsonResponse {
        $this->ensureManager($request);

        $subject = $this->resolveSubject($externalId);
        $validated = $request->validate($assessments->rules(true));

        $assessment = $assessments->create($subject, $validated, $request->user()?->id);

        return response()->json(['data' => MobilePresenter::assessment($assessment)], 201);
    }

    public function update(
        Request $request,
        string $externalId,
        AssessmentService $assessments
    ): JsonResponse {
        $this->ensureManager($request);

        $assessment = $this->resolveAssessment($externalId);
        $validated = $request->validate($assessments->rules(false));

        if ($validated === []) {
            throw ValidationException::withMessages([
                'assessment' => ['Укажите хотя бы одно поле для изменения.'],
            ]);
        }

        $assessment = $assessments->update($assessment, $validated);

        return response()->json(['data' => MobilePresenter::assessment($assessment)]);
    }

    public function destroy(
        Request $request,
        string $externalId,
        AssessmentService $assessments
    ): JsonResponse {
        $this->ensureManager($request);

        $assessment = $this->resolveAssessment($externalId);
        $assessments->delete($assessment);

        return response()->json(['message' => 'Тест удалён.']);
    }

}

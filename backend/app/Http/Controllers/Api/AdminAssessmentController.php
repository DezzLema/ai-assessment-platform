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
 * CRUD тестов для веб-админки. Пути принимают и числовой id, и UUID.
 */
class AdminAssessmentController extends Controller
{
    use EnsuresRoles;
    use ResolvesAssessments;

    // Тесты предмета.
    public function index(Request $request, string $subject, AssessmentService $assessments): JsonResponse
    {
        $this->ensureManager($request);

        $model = $this->resolveSubject($subject);

        return response()->json(['data' => $assessments->listFor($model)]);
    }

    // Создаёт тест у предмета.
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

    // Обновляет тест.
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

    // Удаляет тест вместе с содержимым.
    public function destroy(
        Request $request,
        string $assessment,
        AssessmentService $assessments
    ): JsonResponse {
        $this->ensureManager($request);

        $model = $this->resolveAssessment($assessment);

        // Удаляем тест, а с ним вопросы, материалы и попытки студентов.
        // Админка предупреждает об этом в подтверждении.
        $assessments->delete($model);

        return response()->json(['message' => 'Тест удалён.', 'archived' => false]);
    }

}

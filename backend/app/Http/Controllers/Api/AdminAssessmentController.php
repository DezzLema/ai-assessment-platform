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
         * Удаление теста стирает и его содержимое: вопросы, материалы и
         * попытки студентов. Админка предупреждает об этом в подтверждении,
         * поэтому здесь никакой «тихой» архивации — тест действительно
         * исчезает из списка предмета.
         */
        $assessments->delete($model);

        return response()->json(['message' => 'Тест удалён.', 'archived' => false]);
    }

}

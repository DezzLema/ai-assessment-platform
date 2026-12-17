<?php

use App\Http\Controllers\Api\AdminStatsController;
use App\Http\Controllers\Api\AdminAssessmentController;
use App\Http\Controllers\Api\AssessmentAttemptController;
use App\Http\Controllers\Api\AuthController;
use App\Http\Controllers\Api\MobileAiController;
use App\Http\Controllers\Api\MobileAssessmentController;
use App\Http\Controllers\Api\MobileAttemptController;
use App\Http\Controllers\Api\MobileAuthController;
use App\Http\Controllers\Api\MobileBootstrapController;
use App\Http\Controllers\Api\MobileMaterialController;
use App\Http\Controllers\Api\MobileSubjectController;
use App\Http\Controllers\Api\MobileUserController;
use App\Http\Controllers\Api\PasswordController;
use App\Http\Controllers\Api\RegistrationController;
use App\Http\Controllers\Api\SubjectController;
use App\Http\Controllers\Api\UserManagementController;
use App\Models\Direction;
use Illuminate\Support\Facades\Route;

Route::get('/health', function () {
    return response()->json([
        'status' => 'ok',
        'service' => 'ai-assessment-platform',
    ]);
});

Route::get('/directions', function () {
    return response()->json([
        'data' => Direction::query()
            ->orderBy('name')
            ->get(['id', 'name']),
    ]);
});

Route::middleware('throttle:5,1')->post('/login', [AuthController::class, 'login']);

Route::middleware('throttle:3,1')->post(
    '/register/request-code',
    [RegistrationController::class, 'requestCode']
);

Route::middleware('throttle:5,1')->post(
    '/register/verify',
    [RegistrationController::class, 'verify']
);

/*
|--------------------------------------------------------------------------
| Мобильный клиент (Android/iOS)
|--------------------------------------------------------------------------
| Bearer-токены Sanctum. Формат ответов: {"data": ...} либо
| {"code", "message", "details"}. ID — публичные UUID.
*/
Route::prefix('mobile')->group(function (): void {
    Route::middleware('throttle:10,1')->post('/auth/login', [MobileAuthController::class, 'login']);
    Route::middleware('throttle:3,1')->post('/auth/register/request-code', [MobileAuthController::class, 'requestCode']);
    Route::middleware('throttle:5,1')->post('/auth/register/verify', [MobileAuthController::class, 'verify']);

    // Справочник направлений нужен до входа: в мобильном API id — UUID,
    // веб-маршрут /api/directions отдаёт внутренние целые id.
    Route::get('/directions', [MobileBootstrapController::class, 'directions']);

    Route::middleware('auth:sanctum')->group(function (): void {
        Route::get('/me', [MobileAuthController::class, 'me']);
        Route::patch('/me', [MobileAuthController::class, 'updateProfile']);
        Route::post('/me/password', [PasswordController::class, 'update'])
            ->middleware('throttle:10,1');
        Route::post('/auth/logout', [MobileAuthController::class, 'logout']);
        Route::post('/auth/delete-account', [MobileAuthController::class, 'deleteAccount']);

        Route::get('/bootstrap', MobileBootstrapController::class);
        Route::get('/subjects', [MobileSubjectController::class, 'index']);

        Route::get('/subjects/{subjectExternalId}/questions', [MobileSubjectController::class, 'subjectQuestions']);
        Route::get('/subjects/{subjectExternalId}/materials', [MobileMaterialController::class, 'indexForSubject']);

        // Серверный экзамен: вопросы и баллы считает сервер.
        Route::post('/attempts/start', [MobileAttemptController::class, 'start'])
            ->middleware('throttle:30,1');

        Route::get('/attempts', [MobileAttemptController::class, 'index']);
        Route::post('/attempts', [MobileAttemptController::class, 'store']);
        Route::get('/attempts/{externalId}', [MobileAttemptController::class, 'show']);
        Route::get('/attempts/{externalId}/messages', [MobileAttemptController::class, 'messages']);
        Route::patch('/attempts/{externalId}/questions/{position}', [MobileAttemptController::class, 'answer'])
            ->whereNumber('position')
            ->middleware('throttle:120,1');
        Route::post('/attempts/{externalId}/complete', [MobileAttemptController::class, 'complete'])
            ->middleware('throttle:30,1');
        Route::delete('/attempts/{externalId}', [MobileAttemptController::class, 'destroy']);

        Route::get('/materials/{materialExternalId}/download', [MobileMaterialController::class, 'download'])
            ->name('mobile.materials.download');

        Route::get('/ai', [MobileAiController::class, 'index']);
        Route::patch('/ai/settings', [MobileAiController::class, 'updateSetting']);

    Route::put('/ai/api-key', [MobileAiController::class, 'updateApiKey']);
        Route::get('/ai/prompts/{code}/versions', [MobileAiController::class, 'promptVersions']);
        Route::put('/ai/prompts/{code}', [MobileAiController::class, 'savePrompt']);

        // Админ/преподаватель.
        Route::prefix('admin')->group(function (): void {
            Route::get('/stats', AdminStatsController::class);
            Route::get('/users', [MobileUserController::class, 'index']);
            Route::post('/users', [MobileUserController::class, 'store']);
            Route::patch('/users/{externalId}', [MobileUserController::class, 'update']);
            Route::delete('/users/{externalId}', [MobileUserController::class, 'destroy']);

            Route::get('/subjects', [MobileSubjectController::class, 'index']);
            Route::post('/subjects', [MobileSubjectController::class, 'store']);
            Route::patch('/subjects/{externalId}', [MobileSubjectController::class, 'update']);
            Route::delete('/subjects/{externalId}', [MobileSubjectController::class, 'destroy']);

            Route::get('/subjects/{externalId}/assessments', [MobileAssessmentController::class, 'index']);
            Route::post('/subjects/{externalId}/assessments', [MobileAssessmentController::class, 'store']);
            Route::patch('/assessments/{externalId}', [MobileAssessmentController::class, 'update']);
            Route::delete('/assessments/{externalId}', [MobileAssessmentController::class, 'destroy']);

            Route::get('/subjects/{externalId}/questions', [MobileSubjectController::class, 'questions']);
            Route::get('/subjects/{externalId}/generation', [MobileSubjectController::class, 'generationHistory'])
                ->middleware('throttle:120,1');
            Route::post('/subjects/{externalId}/questions/generate', [MobileSubjectController::class, 'generateQuestions'])
                ->middleware('throttle:10,1');
            Route::get('/questions/generate/{jobExternalId}', [MobileSubjectController::class, 'generationStatus'])
                ->middleware('throttle:120,1');
            Route::post('/questions/generate/{jobExternalId}/cancel', [MobileSubjectController::class, 'cancelGeneration'])
                ->middleware('throttle:30,1');
            Route::post('/subjects/{externalId}/questions', [MobileSubjectController::class, 'storeQuestion']);
            Route::post('/subjects/{externalId}/questions/batch', [MobileSubjectController::class, 'batchQuestions']);
            Route::patch('/subjects/{externalId}/questions/{questionExternalId}', [MobileSubjectController::class, 'updateQuestion']);
            Route::delete('/subjects/{externalId}/questions/{questionExternalId}', [MobileSubjectController::class, 'destroyQuestion']);

            Route::get('/subjects/{subjectExternalId}/materials', [MobileMaterialController::class, 'index']);
            Route::post('/subjects/{subjectExternalId}/materials', [MobileMaterialController::class, 'store'])
                ->middleware('throttle:30,1');
            Route::delete('/materials/{materialExternalId}', [MobileMaterialController::class, 'destroy']);
        });
    });
});

Route::middleware('auth:sanctum')->group(function () {
    Route::get('/admin/subjects', [SubjectController::class, 'index']);
    Route::post('/admin/subjects', [SubjectController::class, 'store']);
    Route::patch('/admin/subjects/{subject}', [SubjectController::class, 'update']);
    Route::get('/admin/subjects/{subject}/assessments', [AdminAssessmentController::class, 'index']);
    Route::post('/admin/subjects/{subject}/assessments', [AdminAssessmentController::class, 'store']);
    Route::patch('/admin/assessments/{assessment}', [AdminAssessmentController::class, 'update']);
    Route::delete('/admin/assessments/{assessment}', [AdminAssessmentController::class, 'destroy']);
    Route::delete('/admin/subjects/{subject}/material', [SubjectController::class, 'destroyMaterial'])
        ->middleware('throttle:30,1');
    Route::post(
        '/admin/subjects/{subject}/material',
        [SubjectController::class, 'uploadMaterial']
    )->middleware('throttle:20,1');
    Route::delete('/admin/subjects/{subject}', [SubjectController::class, 'destroy']);

    Route::get('/admin/users', [UserManagementController::class, 'index']);
    Route::post('/admin/users', [UserManagementController::class, 'store']);
    Route::patch('/admin/users/{user}', [UserManagementController::class, 'update']);
    Route::patch('/admin/users/{user}/role', [UserManagementController::class, 'updateRole']);
    Route::delete('/admin/users/{user}', [UserManagementController::class, 'destroy']);

    Route::get('/admin/stats', AdminStatsController::class);

    Route::get('/me', [AuthController::class, 'me']);
    Route::post('/logout', [AuthController::class, 'logout']);
    Route::post('/me/password', [PasswordController::class, 'update'])
        ->middleware('throttle:10,1');

    Route::get('/subjects', [AssessmentAttemptController::class, 'subjects']);
    Route::post('/subjects/{subject}/attempts', [AssessmentAttemptController::class, 'store'])
        ->middleware('throttle:30,1');

    // Выгрузка объявлена раньше карточки, чтобы `export` не попал в {attemptId}.
    Route::get('/attempts/export', [AssessmentAttemptController::class, 'export']);
    Route::get('/attempts', [AssessmentAttemptController::class, 'index']);
    Route::get('/attempts/{attemptId}', [AssessmentAttemptController::class, 'show']);
    Route::patch('/attempts/{attemptId}/questions/{position}', [AssessmentAttemptController::class, 'updateQuestion'])
        ->whereNumber('position')
        ->middleware('throttle:120,1');
    Route::post('/attempts/{attemptId}/messages', [AssessmentAttemptController::class, 'storeMessage'])
        ->middleware('throttle:60,1');
    Route::post('/attempts/{attemptId}/complete', [AssessmentAttemptController::class, 'complete'])
        ->middleware('throttle:30,1');
});

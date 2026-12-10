<?php

use App\Http\Controllers\Api\AssessmentAttemptController;
use App\Http\Controllers\Api\AuthController;
use App\Http\Controllers\Api\MobileAiController;
use App\Http\Controllers\Api\MobileAttemptController;
use App\Http\Controllers\Api\MobileAuthController;
use App\Http\Controllers\Api\MobileBootstrapController;
use App\Http\Controllers\Api\MobileMaterialController;
use App\Http\Controllers\Api\MobileSubjectController;
use App\Http\Controllers\Api\MobileUserController;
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
| Мобильный клиент (Android)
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
        Route::post('/auth/logout', [MobileAuthController::class, 'logout']);
        Route::post('/auth/delete-account', [MobileAuthController::class, 'deleteAccount']);

        Route::get('/bootstrap', MobileBootstrapController::class);

        Route::get('/subjects', [MobileSubjectController::class, 'index']);
        Route::get('/subjects/{subjectExternalId}/questions', [MobileSubjectController::class, 'subjectQuestions']);
        Route::get('/subjects/{subjectExternalId}/materials', [MobileMaterialController::class, 'indexForSubject']);

        Route::get('/attempts', [MobileAttemptController::class, 'index']);
        Route::post('/attempts', [MobileAttemptController::class, 'store']);
        Route::get('/attempts/{externalId}', [MobileAttemptController::class, 'show']);
        Route::delete('/attempts/{externalId}', [MobileAttemptController::class, 'destroy']);

        Route::get('/materials/{materialExternalId}/download', [MobileMaterialController::class, 'download'])
            ->name('mobile.materials.download');

        Route::get('/ai', [MobileAiController::class, 'index']);
        Route::patch('/ai/settings', [MobileAiController::class, 'updateSetting']);
        Route::get('/ai/prompts/{code}/versions', [MobileAiController::class, 'promptVersions']);
        Route::put('/ai/prompts/{code}', [MobileAiController::class, 'savePrompt']);

        // Админ/преподаватель.
        Route::prefix('admin')->group(function (): void {
            Route::get('/users', [MobileUserController::class, 'index']);
            Route::post('/users', [MobileUserController::class, 'store']);
            Route::patch('/users/{externalId}', [MobileUserController::class, 'update']);
            Route::delete('/users/{externalId}', [MobileUserController::class, 'destroy']);

            Route::get('/subjects', [MobileSubjectController::class, 'index']);
            Route::post('/subjects', [MobileSubjectController::class, 'store']);
            Route::patch('/subjects/{externalId}', [MobileSubjectController::class, 'update']);
            Route::delete('/subjects/{externalId}', [MobileSubjectController::class, 'destroy']);

            Route::get('/subjects/{externalId}/questions', [MobileSubjectController::class, 'questions']);
            Route::post('/subjects/{externalId}/questions', [MobileSubjectController::class, 'storeQuestion']);
            Route::post('/subjects/{externalId}/questions/batch', [MobileSubjectController::class, 'batchQuestions']);
            Route::patch('/subjects/{externalId}/questions/{questionExternalId}', [MobileSubjectController::class, 'updateQuestion']);
            Route::delete('/subjects/{externalId}/questions/{questionExternalId}', [MobileSubjectController::class, 'destroyQuestion']);

            Route::get('/subjects/{subjectExternalId}/materials', [MobileMaterialController::class, 'index']);
            Route::post('/subjects/{subjectExternalId}/materials', [MobileMaterialController::class, 'store']);
            Route::delete('/materials/{materialExternalId}', [MobileMaterialController::class, 'destroy']);
        });
    });
});

Route::middleware('auth:sanctum')->group(function () {
    Route::get('/admin/subjects', [SubjectController::class, 'index']);
    Route::post('/admin/subjects', [SubjectController::class, 'store']);
    Route::patch('/admin/subjects/{subject}', [SubjectController::class, 'update']);
    Route::post(
        '/admin/subjects/{subject}/material',
        [SubjectController::class, 'uploadMaterial']
    );
    Route::delete('/admin/subjects/{subject}', [SubjectController::class, 'destroy']);

    Route::get('/admin/users', [UserManagementController::class, 'index']);
    Route::post('/admin/users', [UserManagementController::class, 'store']);
    Route::patch('/admin/users/{user}/role', [UserManagementController::class, 'updateRole']);
    Route::delete('/admin/users/{user}', [UserManagementController::class, 'destroy']);

    Route::get('/me', [AuthController::class, 'me']);
    Route::post('/logout', [AuthController::class, 'logout']);

    Route::get('/subjects', [AssessmentAttemptController::class, 'subjects']);
    Route::post('/subjects/{subject}/attempts', [AssessmentAttemptController::class, 'store']);

    Route::get('/attempts', [AssessmentAttemptController::class, 'index']);
    Route::get('/attempts/{attemptId}', [AssessmentAttemptController::class, 'show']);
    Route::post('/attempts/{attemptId}/messages', [AssessmentAttemptController::class, 'storeMessage']);
    Route::post('/attempts/{attemptId}/complete', [AssessmentAttemptController::class, 'complete']);
});

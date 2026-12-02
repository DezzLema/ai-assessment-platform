<?php

use App\Http\Controllers\Api\AssessmentAttemptController;
use App\Http\Controllers\Api\AuthController;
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
    Route::patch('/admin/users/{user}/role', [UserManagementController::class, 'updateRole']);

    Route::get('/me', [AuthController::class, 'me']);
    Route::post('/logout', [AuthController::class, 'logout']);

    Route::get('/subjects', [AssessmentAttemptController::class, 'subjects']);
    Route::post('/subjects/{subject}/attempts', [AssessmentAttemptController::class, 'store']);

    Route::get('/attempts', [AssessmentAttemptController::class, 'index']);
    Route::get('/attempts/{attemptId}', [AssessmentAttemptController::class, 'show']);
    Route::post('/attempts/{attemptId}/messages', [AssessmentAttemptController::class, 'storeMessage']);
    Route::post('/attempts/{attemptId}/complete', [AssessmentAttemptController::class, 'complete']);
});
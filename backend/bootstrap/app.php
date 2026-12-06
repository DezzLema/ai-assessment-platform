<?php

use Illuminate\Auth\AuthenticationException;
use Illuminate\Database\Eloquent\ModelNotFoundException;
use Illuminate\Foundation\Application;
use Illuminate\Foundation\Configuration\Exceptions;
use Illuminate\Foundation\Configuration\Middleware;
use Illuminate\Validation\ValidationException;
use Symfony\Component\HttpKernel\Exception\HttpExceptionInterface;

return Application::configure(basePath: dirname(__DIR__))
    ->withRouting(
        web: __DIR__.'/../routes/web.php',
        api: __DIR__.'/../routes/api.php',
        commands: __DIR__.'/../routes/console.php',
        health: '/up',
    )
    ->withMiddleware(function (Middleware $middleware): void {
        $middleware->statefulApi();
    })
    ->withExceptions(function (Exceptions $exceptions): void {
        /*
        |------------------------------------------------------------------
        | Единый формат ошибок мобильного API
        |------------------------------------------------------------------
        | {"code": "...", "message": "...", "details": {...}}
        | Веб-ответы не меняются: там остаётся стандартный Laravel.
        */
        $exceptions->render(function (ValidationException $exception, $request) {
            if (! $request->is('api/mobile/*')) {
                return null;
            }

            return response()->json([
                'code' => 'validation_failed',
                'message' => $exception->getMessage(),
                'details' => ['errors' => $exception->errors()],
            ], 422);
        });

        $exceptions->render(function (AuthenticationException $exception, $request) {
            if (! $request->is('api/mobile/*')) {
                return null;
            }

            return response()->json([
                'code' => 'unauthenticated',
                'message' => 'Требуется вход в систему.',
                'details' => null,
            ], 401);
        });

        $exceptions->render(function (ModelNotFoundException $exception, $request) {
            if (! $request->is('api/mobile/*')) {
                return null;
            }

            return response()->json([
                'code' => 'not_found',
                'message' => 'Запись не найдена.',
                'details' => null,
            ], 404);
        });

        $exceptions->render(function (HttpExceptionInterface $exception, $request) {
            if (! $request->is('api/mobile/*')) {
                return null;
            }

            $status = $exception->getStatusCode();
            $code = match ($status) {
                403 => 'forbidden',
                404 => 'not_found',
                423 => 'account_locked',
                429 => 'too_many_requests',
                default => 'http_'.$status,
            };

            return response()->json([
                'code' => $code,
                'message' => $exception->getMessage() !== ''
                    ? $exception->getMessage()
                    : 'Не удалось выполнить запрос.',
                'details' => null,
            ], $status, $exception->getHeaders());
        });
    })->create();

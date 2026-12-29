<?php

use App\Exceptions\ExamFlowException;
use Illuminate\Auth\AuthenticationException;
use Illuminate\Database\Eloquent\ModelNotFoundException;
use Illuminate\Foundation\Application;
use Illuminate\Foundation\Configuration\Exceptions;
use Illuminate\Foundation\Configuration\Middleware;
use Illuminate\Support\Facades\Log;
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

        /*
         * Ограничение частоты общих API-запросов. Лимитер `api` описан в
         * AppServiceProvider; точечные лимиты на старт/ответ/завершение
         * попытки и загрузку материала заданы в routes/api.php.
         */
        $middleware->throttleApi();

        /*
         * Приложение стоит за Caddy: доверяем заголовкам прокси, чтобы
         * `route()` и cookie получали правильную схему и хост.
         */
        $middleware->trustProxies(at: '*');
    })
    ->withExceptions(function (Exceptions $exceptions): void {
        /*
        |------------------------------------------------------------------
        | Ошибки API (веб и мобильные клиенты)
        |------------------------------------------------------------------
        | Мобильные: {"code": "...", "message": "...", "details": {...}}
        | Веб:       {"code": "...", "message": "...", "errors": {...}} (для 422)
        |
        | Пользователь всегда получает текст на русском. Технические
        | подробности (HTTP-статус, код, метод, путь) пишутся в лог
        | приложения — по ним ошибку можно найти при отладке.
        */
        $logApiError = static function ($request, int $status, string $code, string $kind): void {
            Log::warning('API error', [
                'status' => $status,
                'code' => $code,
                'kind' => $kind,
                'method' => $request->method(),
                'path' => $request->path(),
                'user_id' => $request->user()?->getKey(),
            ]);
        };

        $isMobile = static fn ($request): bool => $request->is('api/mobile/*');

        $defaultMessages = [
            400 => 'Некорректный запрос.',
            401 => 'Требуется вход в систему.',
            403 => 'Недостаточно прав для этого действия.',
            404 => 'Запрошенные данные не найдены.',
            405 => 'Метод не поддерживается.',
            419 => 'Сессия устарела. Обновите страницу и попробуйте снова.',
            423 => 'Аккаунт заблокирован.',
            429 => 'Слишком много запросов. Попробуйте позже.',
        ];

        $exceptions->render(function (ValidationException $exception, $request) use ($logApiError, $isMobile) {
            if (! $request->is('api/*')) {
                return null;
            }

            $logApiError($request, 422, 'validation_failed', 'validation');

            if ($isMobile($request)) {
                return response()->json([
                    'code' => 'validation_failed',
                    'message' => 'Проверьте правильность заполнения полей.',
                    'details' => ['errors' => $exception->errors()],
                ], 422);
            }

            return response()->json([
                'code' => 'validation_failed',
                'message' => 'Проверьте правильность заполнения полей.',
                'errors' => $exception->errors(),
            ], 422);
        });

        /*
         * Ожидаемые ошибки экзамена: window_closed, attempts_exhausted,
         * no_questions, ai_unavailable и т. п.
         */
        $exceptions->render(function (ExamFlowException $exception, $request) use ($logApiError, $isMobile) {
            if (! $request->is('api/*')) {
                return null;
            }

            $logApiError($request, $exception->status, $exception->errorCode, 'exam');

            if ($isMobile($request)) {
                return response()->json([
                    'code' => $exception->errorCode,
                    'message' => $exception->getMessage(),
                    'details' => null,
                ], $exception->status);
            }

            return response()->json([
                'code' => $exception->errorCode,
                'message' => $exception->getMessage(),
            ], $exception->status);
        });

        $exceptions->render(function (AuthenticationException $exception, $request) use ($logApiError, $isMobile) {
            if (! $request->is('api/*')) {
                return null;
            }

            $logApiError($request, 401, 'unauthenticated', 'auth');

            if ($isMobile($request)) {
                return response()->json([
                    'code' => 'unauthenticated',
                    'message' => 'Требуется вход в систему.',
                    'details' => null,
                ], 401);
            }

            return response()->json([
                'code' => 'unauthenticated',
                'message' => 'Требуется вход в систему.',
            ], 401);
        });

        $exceptions->render(function (ModelNotFoundException $exception, $request) use ($logApiError, $isMobile) {
            if (! $request->is('api/*')) {
                return null;
            }

            $logApiError($request, 404, 'not_found', 'model');

            if ($isMobile($request)) {
                return response()->json([
                    'code' => 'not_found',
                    'message' => 'Запись не найдена.',
                    'details' => null,
                ], 404);
            }

            return response()->json([
                'code' => 'not_found',
                'message' => 'Запись не найдена.',
            ], 404);
        });

        $exceptions->render(function (HttpExceptionInterface $exception, $request) use ($logApiError, $isMobile, $defaultMessages) {
            if (! $request->is('api/*')) {
                return null;
            }

            $status = $exception->getStatusCode();
            $code = match ($status) {
                400 => 'bad_request',
                401 => 'unauthenticated',
                403 => 'forbidden',
                404 => 'not_found',
                405 => 'method_not_allowed',
                419 => 'session_expired',
                423 => 'account_locked',
                429 => 'too_many_requests',
                default => 'http_'.$status,
            };

            $logApiError($request, $status, $code, 'http');

            $message = $defaultMessages[$status]
                ?? ($status >= 500 ? 'Сервер временно недоступен. Попробуйте позже.' : 'Не удалось выполнить запрос.');

            if ($isMobile($request)) {
                return response()->json([
                    'code' => $code,
                    'message' => $message,
                    'details' => null,
                ], $status, $exception->getHeaders());
            }

            return response()->json([
                'code' => $code,
                'message' => $message,
            ], $status, $exception->getHeaders());
        });

        /*
         * Непредвиденные ошибки API: пользователю — общий русский текст,
         * подробности — в лог приложения.
         */
        $exceptions->render(function (Throwable $exception, $request) use ($logApiError) {
            if (! $request->is('api/*')) {
                return null;
            }

            if ($exception instanceof ValidationException
                || $exception instanceof ExamFlowException
                || $exception instanceof AuthenticationException
                || $exception instanceof ModelNotFoundException
                || $exception instanceof HttpExceptionInterface) {
                return null;
            }

            $logApiError($request, 500, 'internal_error', 'unhandled');
            Log::error('API unhandled exception', ['exception' => $exception]);

            return response()->json([
                'code' => 'internal_error',
                'message' => 'Внутренняя ошибка сервера. Попробуйте позже.',
                'details' => null,
            ], 500);
        });
    })->create();

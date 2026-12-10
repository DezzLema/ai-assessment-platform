<?php

namespace App\Providers;

use Illuminate\Cache\RateLimiting\Limit;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\RateLimiter;
use Illuminate\Support\Facades\URL;
use Illuminate\Support\ServiceProvider;

class AppServiceProvider extends ServiceProvider
{
    /**
     * Register any application services.
     */
    public function register(): void
    {
        //
    }

    /**
     * Bootstrap any application services.
     */
    public function boot(): void
    {
        /*
         * Базовый лимитер для api-middleware (`throttleApi()`).
         * Точечные лимиты на экзаменационные действия заданы в routes/api.php.
         */
        RateLimiter::for('api', function (Request $request): Limit {
            return Limit::perMinute(120)->by(
                $request->user()?->getAuthIdentifier() ?: $request->ip()
            );
        });

        /*
         * За Caddy (compose.prod.yaml) запросы приходят по HTTPS, а внутри
         * контейнера — по HTTP. Схема из APP_URL делает `route()` и cookie
         * корректными без ручных костылей на каждом маршруте.
         */
        if (str_starts_with((string) config('app.url'), 'https://')) {
            URL::forceScheme('https');
        }
    }
}

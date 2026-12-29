<?php

namespace App\Providers;

use Illuminate\Cache\RateLimiting\Limit;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\RateLimiter;
use Illuminate\Support\Facades\URL;
use Illuminate\Support\ServiceProvider;

class AppServiceProvider extends ServiceProvider
{
    // Регистрация сервисов: пока нечего.
    public function register(): void
    {
        //
    }

    // Настройки на старте приложения.
    public function boot(): void
    {
        // Базовый лимит для api: 120 запросов в минуту. Точечные лимиты
        // на экзаменационные действия заданы в routes/api.php.
        RateLimiter::for('api', function (Request $request): Limit {
            return Limit::perMinute(120)->by(
                $request->user()?->getAuthIdentifier() ?: $request->ip()
            );
        });

        // За прокси снаружи HTTPS, а внутри контейнера HTTP, поэтому схему
        // берём из APP_URL.
        if (str_starts_with((string) config('app.url'), 'https://')) {
            URL::forceScheme('https');
        }
    }
}

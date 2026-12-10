#!/bin/sh
set -e

# APP_KEY должен быть стабильным между перезапусками: смена ключа ломает
# сессии и расшифровку cookie. В production ключ создаётся один раз и
# сохраняется в постоянный volume storage/app (compose.yaml: backend_storage).
KEY_FILE="/var/www/html/storage/app/.app_key"

if [ -z "$APP_KEY" ]; then
    if [ "$APP_ENV" = "production" ]; then
        if [ -s "$KEY_FILE" ]; then
            APP_KEY="$(cat "$KEY_FILE")"
        else
            APP_KEY="$(php artisan key:generate --show)"
            mkdir -p "$(dirname "$KEY_FILE")"
            printf '%s' "$APP_KEY" > "$KEY_FILE"
            chmod 600 "$KEY_FILE"
            echo "[entrypoint] APP_KEY не задан: сгенерирован и сохранён в $KEY_FILE"
        fi
    else
        # Вне production допустим временный ключ на запуск контейнера.
        APP_KEY="$(php artisan key:generate --show)"
        echo "[entrypoint] APP_KEY не задан: используется временный ключ (APP_ENV=$APP_ENV)"
    fi

    export APP_KEY
fi

php artisan config:clear
php artisan migrate --force
php artisan db:seed --force

exec php artisan serve --no-reload --host=0.0.0.0 --port="${PORT:-8000}"

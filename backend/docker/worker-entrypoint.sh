#!/bin/sh
set -e

# Воркер очереди запускается из того же образа, что и backend, но compose
# переопределяет CMD командой queue:work, поэтому docker/entrypoint.sh (он же
# CMD образа) не выполняется и APP_KEY остаётся пустым. Без APP_KEY воркер не
# может расшифровать ключ LLM, сохранённый из админки (таблица ai_credentials),
# и фоновая генерация вопросов уходила бы в ai-agent без заголовка
# X-LLM-Api-Key, то есть с ключом из окружения ai-agent, а не с ключом из UI.
#
# Ключ лежит в постоянном volume storage/app (compose.yaml: backend_storage) и
# создаётся backend'ом. Ждём его появления, чтобы оба контейнера использовали
# один и тот же ключ; если файла нет совсем — создаём, как entrypoint backend.
KEY_FILE="/var/www/html/storage/app/.app_key"

if [ -z "$APP_KEY" ]; then
    i=0
    while [ ! -s "$KEY_FILE" ] && [ "$i" -lt 60 ]; do
        sleep 1
        i=$((i + 1))
    done

    if [ -s "$KEY_FILE" ]; then
        APP_KEY="$(cat "$KEY_FILE")"
    else
        APP_KEY="$(php artisan key:generate --show)"
        mkdir -p "$(dirname "$KEY_FILE")"
        printf '%s' "$APP_KEY" > "$KEY_FILE"
        chmod 600 "$KEY_FILE"
        echo "[worker-entrypoint] APP_KEY не задан: сгенерирован и сохранён в $KEY_FILE"
    fi

    export APP_KEY
fi

exec "$@"

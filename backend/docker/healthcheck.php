<?php

/**
 * Healthcheck контейнера backend для docker compose.
 * Проверяет, что HTTP-сервер отвечает на /api/health.
 */
$response = @file_get_contents('http://127.0.0.1:8000/api/health');

if ($response === false) {
    exit(1);
}

$payload = json_decode($response, true);

exit(($payload['status'] ?? null) === 'ok' ? 0 : 1);

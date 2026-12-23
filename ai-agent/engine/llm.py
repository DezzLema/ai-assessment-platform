"""Клиент облачной модели: OpenAI-совместимый API (`/chat/completions`).

Провайдер по умолчанию — DeepSeek (`https://api.deepseek.com`), он принимает
только `response_format=json_object`, поэтому режим по умолчанию — `object`:
схема ответа уходит в системное сообщение. Режим `json_schema` включается
через `LLM_JSON_MODE=schema`; если сервер такую схему не принимает, клиент
один раз переключается на `json_object` и запоминает режим до перезапуска.

Особенность рассуждающих моделей: `max_tokens` расходуется и на reasoning,
поэтому при пустом `content` запрос повторяется, а затем возвращается понятная
ошибка — вызывающий сервис помечает ответ как «требует проверки», а не теряет его.
"""

import json
import re
import time
import urllib.error
import urllib.request

import config


class LLMError(Exception):
    pass


# "schema" или "object": запоминается, если сервер не принял схему.
_json_mode: str | None = None

RETRYABLE_STATUS = {408, 409, 425, 429, 500, 502, 503, 504}


def _mode() -> str:
    return _json_mode or config.API_JSON_MODE or "schema"


def _request_body(messages, schema, settings, model, mode):
    if mode == "schema":
        response_format = {
            "type": "json_schema",
            "json_schema": {"name": "answer", "schema": schema},
        }
        prepared = messages
    else:
        response_format = {"type": "json_object"}
        prepared = [
            dict(
                messages[0],
                content=messages[0]["content"]
                + "\nJSON schema of the answer:\n"
                + json.dumps(schema, ensure_ascii=False),
            )
        ] + list(messages[1:])

    body = {
        "model": config.resolve_model(model),
        "messages": prepared,
        "temperature": settings.get("temperature", 0.2),
        "max_tokens": settings.get("max_tokens", 2000),
        "response_format": response_format,
    }
    body.update(settings.get("extra") or {})
    return body


def _post(body, timeout):
    request = urllib.request.Request(
        config.API_URL.rstrip("/") + "/chat/completions",
        data=json.dumps(body).encode("utf-8"),
        headers={
            "Content-Type": "application/json",
            "Authorization": "Bearer " + config.current_api_key(),
        },
    )

    with urllib.request.urlopen(request, timeout=timeout) as response:
        return json.loads(response.read())


def _content(payload) -> str:
    choices = payload.get("choices") or []
    if not choices:
        return ""

    message = choices[0].get("message") or {}
    content = message.get("content")

    if isinstance(content, list):
        content = "".join(
            part.get("text", "")
            for part in content
            if isinstance(part, dict)
        )

    if not isinstance(content, str):
        return ""

    return content.strip()


def chat(messages, schema, settings, model=None):
    """Запрос к модели с ответом в JSON. Возвращает текст ответа."""
    global _json_mode

    if not config.is_configured():
        raise LLMError(
            "не задан ключ облачной модели: укажите LLM_API_KEY в .env "
            "или сохраните ключ в админке (экран «ИИ»)"
        )

    last_error: str | None = None

    for attempt in range(config.REQUEST_ATTEMPTS):
        mode = _mode()
        body = _request_body(messages, schema, settings, model, mode)

        try:
            payload = _post(body, config.TIMEOUT)
        except urllib.error.HTTPError as error:
            detail = error.read().decode(errors="replace")[:300]

            if (
                error.code == 400
                and mode == "schema"
                and ("schema" in detail or "response_format" in detail)
            ):
                _json_mode = "object"
                last_error = f"HTTP 400: {detail}"
                continue

            if error.code in RETRYABLE_STATUS and attempt < config.REQUEST_ATTEMPTS - 1:
                last_error = f"HTTP {error.code}: {detail}"
                time.sleep(5 * 3**attempt)
                continue

            raise LLMError(f"HTTP {error.code}: {detail}") from error
        except (OSError, ValueError) as error:
            last_error = f"сервер модели недоступен или ответил неверно: {error}"

            if attempt < config.REQUEST_ATTEMPTS - 1:
                time.sleep(5 * 3**attempt)
                continue

            raise LLMError(last_error) from error

        content = _content(payload)

        if content:
            return content

        finish_reason = None
        choices = payload.get("choices") or []
        if choices:
            finish_reason = choices[0].get("finish_reason")

        last_error = (
            "модель вернула пустой ответ "
            f"(finish_reason={finish_reason}): вероятно, лимит токенов ушёл "
            "на рассуждения — увеличьте max_tokens или смените модель"
        )

        if attempt < config.REQUEST_ATTEMPTS - 1:
            continue

    raise LLMError(last_error or "не удалось получить ответ модели")


def parse_json(text):
    """Достаёт JSON-объект из ответа модели."""
    text = re.sub(r"<think>.*?(</think>|$)", "", text, flags=re.S)
    text = re.sub(r"^```(?:json)?\s*|\s*```$", "", text.strip(), flags=re.I)
    start, end = text.find("{"), text.rfind("}")

    if start < 0 or end <= start:
        raise ValueError("в ответе нет JSON")

    return json.loads(text[start : end + 1])

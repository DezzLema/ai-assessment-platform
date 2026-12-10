"""Клиент BotHub через OpenAI-совместимый API."""

import json
import re
import time
import urllib.error
import urllib.request

import config


class LLMError(Exception):
    pass


_json_mode = None


def _request(messages, schema, settings):
    global _json_mode

    if not config.API_KEY:
        raise LLMError("не задан ключ API: настройте переменную окружения LLM_API_KEY")

    mode = _json_mode or config.API_JSON_MODE

    for attempt in range(4):
        request_messages = messages

        if mode == "schema":
            response_format = {
                "type": "json_schema",
                "json_schema": {
                    "name": "answer",
                    "schema": schema,
                },
            }
        else:
            response_format = {"type": "json_object"}
            request_messages = [
                {
                    **messages[0],
                    "content": (
                        messages[0]["content"]
                        + "\nJSON schema of the answer:\n"
                        + json.dumps(schema, ensure_ascii=False)
                    ),
                },
                *messages[1:],
            ]

        body = {
            "model": config.MODEL,
            "messages": request_messages,
            "temperature": settings["temperature"],
            "max_tokens": settings["max_tokens"],
            "response_format": response_format,
            **settings.get("extra", {}),
        }

        request = urllib.request.Request(
            config.API_URL + "/chat/completions",
            data=json.dumps(body, ensure_ascii=False).encode("utf-8"),
            headers={
                "Content-Type": "application/json",
                "Authorization": f"Bearer {config.API_KEY}",
            },
        )

        try:
            with urllib.request.urlopen(request, timeout=600) as response:
                data = json.loads(response.read())
            return data["choices"][0]["message"].get("content") or ""

        except urllib.error.HTTPError as error:
            detail = error.read().decode(errors="replace")[:300]

            if (
                error.code == 400
                and mode == "schema"
                and ("schema" in detail.lower() or "response_format" in detail.lower())
            ):
                mode = _json_mode = "object"
                continue

            if error.code in (429, 500, 502, 503, 504) and attempt < 3:
                time.sleep(5 * 3**attempt)
                continue

            raise LLMError(f"HTTP {error.code}: {detail}") from error

        except (OSError, KeyError, IndexError, ValueError) as error:
            if attempt < 3:
                time.sleep(5 * 3**attempt)
                continue

            raise LLMError(
                f"сервер модели недоступен или вернул некорректный ответ: {error}"
            ) from error

    raise LLMError("не удалось получить ответ модели")


def chat(messages, schema, settings):
    return _request(messages, schema, settings)


def parse_json(text):
    text = re.sub(r"<think>.*?(</think>|$)", "", text, flags=re.S)
    start, end = text.find("{"), text.rfind("}")

    if start < 0 or end <= start:
        raise ValueError("в ответе нет JSON")

    return json.loads(text[start : end + 1])

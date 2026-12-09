"""Клиент модели: облако с OpenAI-совместимым API (BotHub)."""
import json
import re
import time
import urllib.error
import urllib.request

import config


class LLMError(Exception):
    pass


_json_mode = None   # "schema" или "object": запоминается, если сервер не принял схему


def _request(messages, schema, settings):
    """/chat/completions. Схему передаём через response_format; если сервер её не принимает,
    переходим на json_object (схема тогда добавляется в системное сообщение)."""
    global _json_mode
    if not config.API_KEY:
        raise LLMError("не задан ключ API: переменная окружения LLM_API_KEY или config.API_KEY")
    mode = _json_mode or config.API_JSON_MODE
    for attempt in range(4):
        msgs = messages
        if mode == "schema":
            fmt = {"type": "json_schema", "json_schema": {"name": "answer", "schema": schema}}
        else:
            fmt = {"type": "json_object"}
            msgs = [dict(messages[0], content=messages[0]["content"] + "\nJSON schema of the answer:\n"
                         + json.dumps(schema))] + messages[1:]
        body = {"model": config.MODEL, "messages": msgs, "temperature": settings["temperature"],
                "max_tokens": settings["max_tokens"], "response_format": fmt, **settings.get("extra", {})}
        req = urllib.request.Request(
            config.API_URL.rstrip("/") + "/chat/completions",
            data=json.dumps(body).encode("utf-8"),
            headers={"Content-Type": "application/json", "Authorization": "Bearer " + config.API_KEY},
        )
        try:
            with urllib.request.urlopen(req, timeout=600) as resp:
                data = json.loads(resp.read())
            return data["choices"][0]["message"].get("content") or ""
        except urllib.error.HTTPError as e:
            detail = e.read().decode(errors="replace")[:300]
            if e.code == 400 and mode == "schema" and ("schema" in detail or "response_format" in detail):
                mode = _json_mode = "object"      # сервер не поддерживает схему: пробуем json_object
                continue
            if e.code in (429, 500, 502, 503, 504) and attempt < 3:
                time.sleep(5 * 3 ** attempt)      # 5, 15, 45 с
                continue
            raise LLMError(f"HTTP {e.code}: {detail}")
        except (OSError, KeyError, IndexError, ValueError) as e:
            if attempt < 3:
                time.sleep(5 * 3 ** attempt)
                continue
            raise LLMError(f"сервер модели недоступен или ответил неверно: {e}")
    raise LLMError("не удалось получить ответ модели")


def chat(messages, schema, settings):
    """Запрос с ответом в JSON по схеме. settings: max_tokens, temperature, extra (доп. параметры запроса)."""
    return _request(messages, schema, settings)


def parse_json(text):
    """Достаёт JSON-объект из ответа (убирает <think>…</think> и лишний текст)."""
    text = re.sub(r"<think>.*?(</think>|$)", "", text, flags=re.S)
    start, end = text.find("{"), text.rfind("}")
    if start < 0 or end <= start:
        raise ValueError("в ответе нет JSON")
    return json.loads(text[start:end + 1])
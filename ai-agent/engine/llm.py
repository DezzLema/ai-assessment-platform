"""Клиент Ollama (родной API)."""
import json
import re
import urllib.error
import urllib.request

import config


class LLMError(Exception):
    pass


def _request(messages, schema, think, settings, model=None):
    body = {
        "model": config.resolve_model(model),
        "messages": messages,
        "stream": False,
        "think": think,
        "format": schema,
        "options": {
            "temperature": settings["temperature"],
            "num_predict": settings["max_tokens"],
            "num_ctx": config.NUM_CTX,
        },
    }
    req = urllib.request.Request(
        config.OLLAMA_URL.rstrip("/") + "/api/chat",
        data=json.dumps(body).encode("utf-8"),
        headers={"Content-Type": "application/json"},
    )
    try:
        with urllib.request.urlopen(req, timeout=1800) as resp:
            data = json.loads(resp.read())
    except urllib.error.HTTPError as e:
        raise LLMError(f"HTTP {e.code}: {e.read().decode(errors='replace')[:300]}")
    except OSError as e:
        raise LLMError(f"сервер модели недоступен: {e}")
    return data["message"]["content"] or ""


def chat(messages, schema, settings, model=None):
    """Запрос с ответом в JSON по схеме. settings: think, max_tokens, temperature."""
    text = _request(messages, schema, settings["think"], settings, model)
    if settings["think"] and not text.strip():
        # Пустой ответ (токены ушли на рассуждения): повторяем без рассуждений
        text = _request(messages, schema, False, settings, model)
    return text


def parse_json(text):
    """Достаёт JSON-объект из ответа (убирает <think>…</think> и лишний текст)."""
    text = re.sub(r"<think>.*?(</think>|$)", "", text, flags=re.S)
    start, end = text.find("{"), text.rfind("}")
    if start < 0 or end <= start:
        raise ValueError("в ответе нет JSON")
    return json.loads(text[start:end + 1])

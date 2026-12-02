FROM python:3.12-slim

WORKDIR /app

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY api.py .
COPY engine ./engine

ENV PYTHONUNBUFFERED=1
ENV PYTHONPATH=/app/engine

EXPOSE 8100

CMD ["uvicorn", "api:app", "--host", "0.0.0.0", "--port", "8100"]
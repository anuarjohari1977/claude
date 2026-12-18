ARG PYTHON_VERSION=3.12
FROM python:${PYTHON_VERSION}-slim-bookworm

ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 PIP_DISABLE_PIP_VERSION_CHECK=1

RUN apt-get update && apt-get install -y --no-install-recommends tini ca-certificates \
    && rm -rf /var/lib/apt/lists/*

# Aplikasi portal
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

# Venv berasingan untuk skrip Python yang diuji (supaya tidak campur dengan portal)
COPY sandbox-requirements.txt /opt/sandbox-requirements.txt
RUN python -m venv /opt/sandbox \
    && /opt/sandbox/bin/pip install --no-cache-dir -r /opt/sandbox-requirements.txt

COPY app/ /app/app/

# Portal berjalan sebagai root supaya boleh lindungi /secrets & /data,
# tetapi SKRIP UJIAN dijalankan sebagai www-data (uid 33), sama seperti bekas PHP.
EXPOSE 8000
ENTRYPOINT ["/usr/bin/tini", "--"]
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000", "--proxy-headers"]

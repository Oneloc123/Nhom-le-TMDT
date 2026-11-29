#!/usr/bin/env bash
# Script khởi chạy PrintKraft Chatbot Microservice (Local + MySQL)
# Mặc định: http://127.0.0.1:5005 (có thể override bằng PORT=8000, DATA_SOURCE=mysql, ...)

PYTHON_BIN=$(which python3 || which python)

if [ -z "$PYTHON_BIN" ]; then
    echo "[LỖI] Không tìm thấy python3 trên máy tính của bạn!"
    exit 1
fi

DIR="$( cd "$( dirname "${BASH_SOURCE[0]}" )" >/dev/null 2>&1 && pwd )"
cd "$DIR"

HOST_ARG="${HOST:-127.0.0.1}"
PORT_ARG="${PORT:-5005}"

export DATA_SOURCE="${DATA_SOURCE:-mysql}"
export CATALOG_CACHE_TTL="${CATALOG_CACHE_TTL:-15}"

echo "=================================================================="
echo " Đang khởi chạy PrintKraft Chatbot Microservice"
echo " URL: http://${HOST_ARG}:${PORT_ARG} | DATA_SOURCE=${DATA_SOURCE}"
echo "=================================================================="

exec "$PYTHON_BIN" ml/server.py --host "$HOST_ARG" --port "$PORT_ARG"

"""SOA – Service Registry: tự đăng ký ETA Service vào Consul qua HTTP API.

Chỉ chạy khi có biến môi trường CONSUL_HTTP_ADDR (docker compose). Consul kiểm tra sức khỏe qua
/api/eta/health; API Gateway tìm dịch vụ theo tên "eta-service" (lb://eta-service).
"""
from __future__ import annotations

import json
import logging
import os
import threading
import time
import urllib.request

SERVICE_NAME = "eta-service"
log = logging.getLogger("uvicorn.error")


def _put(url: str, body: dict | None = None) -> None:
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, method="PUT", headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=5) as resp:  # noqa: S310 – địa chỉ Consul nội bộ
        resp.read()


def _service_id() -> tuple[str, str, int]:
    address = os.getenv("SERVICE_ADDRESS", SERVICE_NAME)
    port = int(os.getenv("PORT", "8085"))
    return f"{SERVICE_NAME}-{address}-{port}", address, port


def register() -> None:
    consul = os.getenv("CONSUL_HTTP_ADDR")
    if not consul:
        return
    service_id, address, port = _service_id()
    body = {
        "ID": service_id,
        "Name": SERVICE_NAME,
        "Address": address,
        "Port": port,
        "Tags": ["python", "fastapi", "domain4", "ml"],
        "Meta": {"openapi": "/openapi.json"},
        "Check": {
            "HTTP": f"http://{address}:{port}/api/eta/health",
            "Interval": "10s",
            "Timeout": "3s",
            "DeregisterCriticalServiceAfter": "1m",
        },
    }

    def worker() -> None:
        for attempt in range(1, 11):
            try:
                _put(f"{consul}/v1/agent/service/register", body)
                log.info("[consul] Registered %s at %s:%s", service_id, address, port)
                return
            except Exception as exc:  # noqa: BLE001
                log.warning("[consul] Register attempt %s/10 failed: %s", attempt, exc)
                time.sleep(3)

    # Chạy nền để không làm chậm khởi động nếu Consul lên sau
    threading.Thread(target=worker, daemon=True).start()


def deregister() -> None:
    consul = os.getenv("CONSUL_HTTP_ADDR")
    if not consul:
        return
    service_id, _, _ = _service_id()
    try:
        _put(f"{consul}/v1/agent/service/deregister/{service_id}")
        log.info("[consul] Deregistered %s", service_id)
    except Exception as exc:  # noqa: BLE001
        log.warning("[consul] Deregister failed: %s", exc)

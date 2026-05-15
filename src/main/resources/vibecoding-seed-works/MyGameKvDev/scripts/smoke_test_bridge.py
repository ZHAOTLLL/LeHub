#!/usr/bin/env python3
"""
对 archive_http_bridge 做一轮最小烟测：
- 健康检查
- 初始化世界（若尚未初始化）
- meta/lords_json / MGet
- 地图割地并恢复
- 资源增减并恢复
"""

from __future__ import annotations

import json
import sys
import time
import urllib.parse
import urllib.request


def http_get(base: str, path: str) -> tuple[int, str]:
    with urllib.request.urlopen(base + path, timeout=30) as resp:
        return resp.status, resp.read().decode("utf-8", errors="replace")


def http_post_form(base: str, path: str, payload: dict[str, str]) -> tuple[int, str]:
    body = urllib.parse.urlencode(payload).encode("utf-8")
    req = urllib.request.Request(base + path, data=body, headers={"Content-Type": "application/x-www-form-urlencoded"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        return resp.status, resp.read().decode("utf-8", errors="replace")


def http_post_json(base: str, path: str, payload: object) -> tuple[int, str]:
    body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(base + path, data=body, headers={"Content-Type": "application/json; charset=utf-8"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        return resp.status, resp.read().decode("utf-8", errors="replace")


def api_get(base: str, key: str) -> dict:
    _, text = http_get(base, "/api/get?" + urllib.parse.urlencode({"key": key, "client_id": "smoke_test"}))
    return json.loads(text)


def api_put(base: str, key: str, value: str, op: str = "Put") -> dict:
    _, text = http_post_form(
        base,
        "/api/putappend",
        {"key": key, "value": value, "op": op, "client_id": "smoke_test"},
    )
    return json.loads(text)


def api_mget(base: str, keys: list[str]) -> dict:
    _, text = http_post_json(base, "/api/mget?client_id=smoke_test", keys)
    return json.loads(text)


def require(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)


def main() -> int:
    base = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:8765"

    status, text = http_get(base, "/health")
    require(status == 200 and '"ok":true' in text, "health check failed")

    status, text = http_get(base, "/api/init_world?" + urllib.parse.urlencode({"seed": str(int(time.time()))}))
    require(status == 200, "init_world request failed")

    lords_resp = api_get(base, "meta/lords_json")
    require(lords_resp.get("ok") and lords_resp.get("err") == "OK", "meta/lords_json unavailable")
    lords = json.loads(lords_resp["value"])
    require(len(lords) >= 2, "need at least two lords")

    first = lords[0]
    second = lords[1]
    first_id = str(first["id"])
    second_id = str(second["id"])
    region = first.get("region") or ("R-" + first_id)
    cell_key = f"territory/{region}/C0_0"
    resource_key = f"player/{first_id}/resource"

    cell_before = api_get(base, cell_key)
    require(cell_before.get("ok") and cell_before.get("err") == "OK", "initial cell read failed")
    cell_value_before = cell_before["value"]
    resource_before = api_get(base, resource_key)
    require(resource_before.get("ok") and resource_before.get("err") == "OK", "initial resource read failed")
    resource_value_before = int(resource_before["value"] or "0")

    mget_resp = api_mget(base, [cell_key, resource_key, "meta/world_version"])
    require(mget_resp.get("ok") and mget_resp.get("n") == 3, "mget failed")

    transfer_value = "owner=%s;lord=%s;r=0;c=0" % (second_id, second_id)
    transfer_resp = api_put(base, cell_key, transfer_value)
    require(transfer_resp.get("ok") and transfer_resp.get("err") == "OK", "transfer write failed")
    cell_after = api_get(base, cell_key)
    require(second_id in cell_after.get("value", ""), "transfer verification failed")

    restore_resp = api_put(base, cell_key, cell_value_before)
    require(restore_resp.get("ok") and restore_resp.get("err") == "OK", "cell restore failed")

    resource_mid = resource_value_before + 1234
    res_write = api_put(base, resource_key, str(resource_mid))
    require(res_write.get("ok") and res_write.get("err") == "OK", "resource write failed")
    resource_after = api_get(base, resource_key)
    require(int(resource_after.get("value") or "0") == resource_mid, "resource verification failed")

    resource_restore = api_put(base, resource_key, str(resource_value_before))
    require(resource_restore.get("ok") and resource_restore.get("err") == "OK", "resource restore failed")

    print("smoke test passed")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:  # pragma: no cover - smoke helper
        print("smoke test failed:", exc, file=sys.stderr)
        raise SystemExit(1)

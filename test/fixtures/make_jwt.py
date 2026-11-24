# -*- coding: utf-8 -*-
"""生成测试用 JWT，避免依赖登录接口。与 oa-common 的 JwtUtil 使用同一 secret 与 HS256。"""
import base64
import hashlib
import hmac
import json
import sys
import time

SECRET = "oa-platform-secret-key-min-32-chars!!"


def b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def make(user_id="u1", employee_id="e1", roles=("admin",), ttl=3600) -> str:
    header = {"alg": "HS256", "typ": "JWT"}
    now = int(time.time())
    payload = {
        "UserId": user_id,
        "EmployeeId": employee_id,
        "Roles": list(roles),
        "iat": now,
        "exp": now + ttl,
    }
    signing_input = f"{b64(json.dumps(header, separators=(',', ':')).encode())}." \
                    f"{b64(json.dumps(payload, separators=(',', ':')).encode())}"
    sig = hmac.new(SECRET.encode(), signing_input.encode(), hashlib.sha256).digest()
    return f"{signing_input}.{b64(sig)}"


if __name__ == "__main__":
    print(make(*(sys.argv[1:] or [])))

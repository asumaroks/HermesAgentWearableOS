import base64
import binascii
import json
import math


CAPABILITIES = ("location", "camera", "screen")


def decode_reply(reply, capability):
    if capability not in CAPABILITIES:
        raise ValueError("Unsupported device capability")
    if not isinstance(reply, dict) or reply.get("error") or not reply.get("value"):
        raise ValueError("Device request declined, cancelled, or timed out")
    if not isinstance(reply["value"], str) or len(reply["value"]) > 3 * 1024 * 1024:
        raise ValueError("Invalid device response")
    try:
        data = json.loads(reply["value"])
    except (TypeError, ValueError) as exc:
        raise ValueError("Invalid device response") from exc
    if not isinstance(data, dict):
        raise ValueError("Invalid device response")
    if capability == "location":
        for name, limit in (("latitude", 90), ("longitude", 180)):
            value = data.get(name)
            if isinstance(value, bool) or not isinstance(value, (float, int)) or not math.isfinite(value) or abs(value) > limit:
                raise ValueError("Invalid coordinates")
        for name in ("accuracy_m", "age_seconds"):
            value = data.get(name)
            if isinstance(value, bool) or not isinstance(value, (float, int)) or not math.isfinite(value) or value < 0:
                raise ValueError("Location age and accuracy required")
        return data
    mime = data.get("mime")
    if mime not in ("image/jpeg", "image/png"):
        raise ValueError("Unsupported image type")
    try:
        raw = base64.b64decode(data.get("content_base64", ""), validate=True)
    except (binascii.Error, ValueError, TypeError) as exc:
        raise ValueError("Invalid image encoding") from exc
    magic = b"\xff\xd8\xff" if mime == "image/jpeg" else b"\x89PNG\r\n\x1a\n"
    if not raw.startswith(magic) or len(raw) > 2 * 1024 * 1024:
        raise ValueError("Invalid or oversized image")
    return data


def session_for_task(sessions, task_id):
    if not task_id:
        return None
    matches = [(sid, record) for sid, record in sessions.items() if sid == task_id or record.get("session_key") == task_id]
    return matches[0][0] if len(matches) == 1 else None

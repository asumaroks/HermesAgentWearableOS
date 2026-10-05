import asyncio
import json
import os

from .bridge import CAPABILITIES, decode_reply, session_for_task


def _enabled():
    return os.environ.get("HERMES_WEAR_DEVICE_TOOLS") == "1"


def _request(capability, question, task_id):
    if not _enabled():
        raise ValueError("Enable HERMES_WEAR_DEVICE_TOOLS=1 on the Dashboard to use device tools")
    from tui_gateway import server, server_requests
    with server._sessions_lock:
        sid = session_for_task(server._sessions, task_id)
    if sid is None:
        raise ValueError("No matching live Gateway session; device tools require the shared Dashboard runtime")
    reply = server_requests.send("device." + capability, sid, {"question": question}, timeout=180)
    return decode_reply(reply, capability)


def _handler(capability):
    async def handle(args, task_id=None, session_id=None, **kwargs):
        question = str(args.get("question", "")).strip()[:4000]
        if not question:
            return json.dumps({"error": "A question explaining the requested action is required"})
        try:
            data = await asyncio.to_thread(_request, capability, question, task_id or session_id)
            if capability == "location":
                return json.dumps(data, ensure_ascii=False)
            from tools.vision_tools import _handle_vision_analyze
            return await _handle_vision_analyze({"image_url": "data:" + data["mime"] + ";base64," + data["content_base64"], "question": question}, task_id=task_id or session_id)
        except Exception as exc:
            return json.dumps({"error": str(exc)}, ensure_ascii=False)
    return handle


def register(ctx):
    from tui_gateway.contracts.registry import SERVER_REQUESTS, server_request
    from tui_gateway.contracts.server_requests import ServerRequestParams
    from tui_gateway.contracts.base import Result

    class DeviceRequest(ServerRequestParams):
        question: str

    class DeviceResult(Result):
        value: str | None = None
        error: str | None = None

    for capability in CAPABILITIES:
        method = "device." + capability
        if method not in SERVER_REQUESTS:
            server_request(method, params=DeviceRequest, result=DeviceResult, doc="Consent-based Hermes Wear capability")
        name = "wear_" + capability
        ctx.register_tool(name=name, toolset="hermes_wear", schema={
            "name": name,
            "description": {"location": "Ask the connected Hermes Wear user for approximate location; requires explicit consent and includes age and accuracy.",
                            "camera": "Ask the connected Hermes Wear user to take a camera photo and analyze it; requires explicit consent.",
                            "screen": "Ask the connected Hermes Wear user for one screenshot and analyze it; requires explicit consent and Android screen sharing approval."}[capability],
            "parameters": {"type": "object", "properties": {"question": {"type": "string", "description": "Explain why this action is needed; for images, the question to answer."}}, "required": ["question"], "additionalProperties": False}
        }, handler=_handler(capability), check_fn=_enabled, is_async=True, emoji="⌚")

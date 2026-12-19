"""Local deterministic OpenAI-compatible adapter for isolated acceptance runs."""

import json
import os
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        data = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        model = data["model"]
        if model == "slow":
            time.sleep(6)
        if model == "fail":
            self.send_error(503)
            return
        if model == "once" and not getattr(self.server, "failed", False):
            self.server.failed = True
            self.send_error(503)
            return
        if model == "vision" and isinstance(data["messages"][1]["content"], list):
            parts = data["messages"][1]["content"]
            if (
                "Use the attached crops" not in data["messages"][0]["content"]
                or "repeated text" in parts[0]["text"]
                or len(parts) != 3
                or any(
                    not part["image_url"]["url"].startswith(
                        "data:image/png;base64,iVBOR"
                    )
                    for part in parts[1:]
                )
            ):
                self.send_error(400)
                return
        text = "mock " + model
        try:
            payload = json.loads(data["messages"][1]["content"])
            for s in payload["sources"]:
                text += f" [{s['item']}] " + s["text"][:25]
        except (ValueError, KeyError, TypeError):
            pass
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.end_headers()
        try:
            self.wfile.write(
                json.dumps(
                    {
                        "choices": [{"message": {"content": text}}],
                        "usage": {"total_tokens": 10},
                    }
                ).encode()
            )
        except BrokenPipeError:
            pass


if __name__ == "__main__":
    ThreadingHTTPServer(
        ("127.0.0.1", int(os.environ["STUB_PORT"])), Handler
    ).serve_forever()

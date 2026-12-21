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
        if data.get("stream") and isinstance(data["messages"][1]["content"], str):
            question = json.loads(data["messages"][1]["content"]).get("question")
            if question in ("stream demo", "stop demo"):
                self.send_response(200)
                self.send_header("Content-Type", "text/event-stream")
                self.end_headers()

                def chunk(**delta):
                    event = {"choices": [{"delta": delta}]}
                    self.wfile.write(("data: " + json.dumps(event) + "\n\n").encode())
                    self.wfile.flush()

                try:
                    chunk(
                        reasoning_content="private trace",
                        reasoning_summary="Checking evidence",
                    )
                    time.sleep(1.3)
                    chunk(content="Approach: Compare both sources.\n\n**First part**")
                    time.sleep(1.5)
                    chunk(content=" and second part")
                    self.wfile.write(b"data: [DONE]\n\n")
                except (BrokenPipeError, ConnectionResetError):
                    pass
                return
        text = "mock " + model
        try:
            payload = json.loads(data["messages"][1]["content"])
            for s in payload["sources"]:
                text += f" [{s['item']}] " + s["text"][:25]
            if payload.get("question") in ("What is selected?", "global topic"):
                text += r"""

**结论的不确定性说明**：
* 基于提供的文本片段 [item 1]。
* 公式 \(x_1 + x_2\) 和 $a^2$。

### 示例
1. 保留 `**代码**`。
2. [来源](https://arxiv.org/)

| 符号 | 含义 |
| --- | --- |
| $n$ | 长度 |

```python
print("$x$ **raw**")
```

$$\sum_{i=1}^n x_i$$

<img src="x"> ![remote](https://example.org/image) [unsafe](javascript:void)
"""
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

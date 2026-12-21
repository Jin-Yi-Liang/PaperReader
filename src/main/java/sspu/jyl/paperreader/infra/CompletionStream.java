package sspu.jyl.paperreader.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.concurrent.Flow;
import sspu.jyl.paperreader.service.agent.AgentRuntime;

/** One chat-completions response. Only the visible answer is eligible for conversation history. */
final class CompletionStream implements Flow.Subscriber<String> {
  private final ObjectMapper json;
  private final AgentRuntime.Output output;
  private final StringBuilder content = new StringBuilder();
  private final StringBuilder pending = new StringBuilder();
  private final StringBuilder fallback = new StringBuilder();
  private boolean events, finished, hidden;
  private JsonNode usage;
  private Throwable failure;
  volatile long lastEvent = System.nanoTime();

  CompletionStream(ObjectMapper json, AgentRuntime.Output output) {
    this.json = json;
    this.output = output;
  }

  public void onSubscribe(Flow.Subscription subscription) {
    subscription.request(Long.MAX_VALUE);
  }

  public void onError(Throwable error) {
    failure = error;
  }

  public void onComplete() {}

  public void onNext(String line) {
    if (failure != null || line.isBlank() || line.startsWith(":")) return;
    if (!line.startsWith("data:")) {
      if (!events && !line.startsWith("event:")) fallback.append(line).append('\n');
      return;
    }
    events = true;
    String value = line.substring(5).strip();
    if (value.isEmpty()) return;
    if ("[DONE]".equals(value)) {
      finished = true;
      return;
    }
    try {
      JsonNode data = json.readTree(value);
      if (data.has("error")) throw new IOException("流式响应异常");
      lastEvent = System.nanoTime();
      if (data.hasNonNull("usage")) usage = data.get("usage");
      var choice = data.at("/choices/0");
      if (choice.hasNonNull("finish_reason")) finished = true;
      var delta = choice.path("delta");
      var summary = delta.path("reasoning_summary").asText("");
      var thinking = delta.path("reasoning_content").asText(delta.path("reasoning").asText(""));
      if (!thinking.isEmpty() || !summary.isEmpty()) output.thinking(thinking.length(), summary);
      visible(delta.path("content").asText(""), false);
    } catch (IOException e) {
      failure = e;
    }
  }

  // Some providers put <think> sections inside content, even across chunk boundaries.
  private void visible(String delta, boolean end) {
    pending.append(delta);
    while (!pending.isEmpty()) {
      String tag = hidden ? "</think>" : "<think>";
      int at = pending.indexOf(tag);
      int n = at < 0 ? pending.length() : at;
      if (at < 0 && !end) {
        int last = pending.lastIndexOf("<");
        if (last >= 0 && n - last < tag.length() && tag.startsWith(pending.substring(last)))
          n = last;
      }
      if (n > 0) {
        if (hidden) output.thinking(n, "");
        else {
          String text = pending.substring(0, n);
          content.append(text);
          output.append(text);
        }
        pending.delete(0, n);
      }
      if (at < 0) return;
      pending.delete(0, tag.length());
      hidden = !hidden;
    }
  }

  AgentRuntime.Reply finish() throws IOException {
    if (failure != null || (events && !finished)) throw new IOException("回答未完整返回", failure);
    if (!events) {
      // A server may ignore stream=true and return a normal JSON response. Never resend the prompt.
      var data = json.readTree(fallback.toString());
      if (data == null || data.isMissingNode()) throw new IOException("模型未返回数据");
      visible(data.at("/choices/0/message/content").asText(""), true);
      usage = data.get("usage");
    }
    visible("", true);
    if (content.toString().isBlank() || hidden) throw new IOException("模型没有返回完整内容");
    return new AgentRuntime.Reply(content.toString(), usage);
  }
}

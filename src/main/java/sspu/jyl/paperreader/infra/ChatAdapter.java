package sspu.jyl.paperreader.infra;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import sspu.jyl.paperreader.domain.ModelChoice;
import sspu.jyl.paperreader.service.agent.*;

@Component
public record ChatAdapter(ObjectMapper json, Environment env) implements AgentRuntime {
  static final HttpClient client =
      HttpClient.newBuilder()
          .connectTimeout(Duration.ofSeconds(10))
          .followRedirects(HttpClient.Redirect.NEVER)
          .version(HttpClient.Version.HTTP_1_1)
          .build();

  public Reply generate(
      ModelChoice model, String instructions, String context, List<String> pngImages)
      throws IOException, InterruptedException {
    return stream(model, instructions, context, pngImages, null);
  }

  @Override
  public Reply stream(
      ModelChoice model, String instructions, String context, List<String> pngImages, Output output)
      throws IOException, InterruptedException {
    var content = new ArrayList<Object>();
    content.add(Map.of("type", "text", "text", context));
    for (String image : pngImages)
      content.add(
          Map.of(
              "type", "image_url", "image_url", Map.of("url", "data:image/png;base64," + image)));
    var body = new LinkedHashMap<String, Object>();
    body.put("model", model.model());
    body.put(
        "messages",
        List.of(
            Map.of("role", "system", "content", instructions),
            Map.of("role", "user", "content", pngImages.isEmpty() ? context : content)));
    if (output != null) body.put("stream", true);
    var timeout = Duration.ofSeconds(env.getProperty("MODEL_TIMEOUT", Integer.class, 90));
    var request =
        HttpRequest.newBuilder(
                URI.create(
                    model.endpoint()
                        + (model.id() == 0
                            ? env.getProperty("MODEL_COMPLETIONS_PATH", "/v1/chat/completions")
                            : "/v1/chat/completions")))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
    if (!model.key().isBlank()) request.header("Authorization", "Bearer " + model.key());
    if (output != null) return receive(request.build(), timeout, output);
    var result =
        client.send(request.timeout(timeout).build(), HttpResponse.BodyHandlers.ofByteArray());
    if (result.statusCode() != 200) throw new IOException("模型不可用");
    var data = json.readTree(result.body());
    String text = data.at("/choices/0/message/content").asText("");
    if (text.isBlank()) throw new IOException("模型没有返回内容");
    return new Reply(text, data.get("usage"));
  }

  private Reply receive(HttpRequest request, Duration timeout, Output output)
      throws IOException, InterruptedException {
    var lines = new CompletionStream(json, output);
    HttpResponse.BodyHandler<Void> handler =
        info ->
            info.statusCode() == 200
                ? HttpResponse.BodySubscribers.fromLineSubscriber(lines)
                : HttpResponse.BodySubscribers.replacing(null);
    var response = client.sendAsync(request, handler);
    try {
      while (true) {
        long remaining = timeout.toNanos() - (System.nanoTime() - lines.lastEvent);
        if (remaining <= 0) throw new HttpTimeoutException("模型响应超时");
        try {
          if (response.get(remaining, TimeUnit.NANOSECONDS).statusCode() != 200)
            throw new IOException("模型不可用");
          return lines.finish();
        } catch (TimeoutException e) {
          // A long answer may still be emitting tokens. Check the idle time again.
        }
      }
    } catch (ExecutionException e) {
      throw new IOException("模型响应中断", e.getCause());
    } finally {
      if (!response.isDone()) response.cancel(true);
    }
  }
}

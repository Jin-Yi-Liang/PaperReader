package sspu.jyl.paperreader.infra;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import sspu.jyl.paperreader.agent.*;

@Component
public record ChatAdapter(ObjectMapper json, Environment env) implements AgentRuntime {
  static final HttpClient client =
      HttpClient.newBuilder()
          .connectTimeout(Duration.ofSeconds(10))
          .followRedirects(HttpClient.Redirect.NEVER)
          .version(HttpClient.Version.HTTP_1_1)
          .build();

  public Reply generate(
      Models.Choice model, String instructions, String context, List<String> pngImages)
      throws IOException, InterruptedException {
    var content = new ArrayList<Object>();
    content.add(Map.of("type", "text", "text", context));
    for (String image : pngImages)
      content.add(
          Map.of(
              "type", "image_url", "image_url", Map.of("url", "data:image/png;base64," + image)));
    var body =
        Map.of(
            "model",
            model.model(),
            "messages",
            List.of(
                Map.of("role", "system", "content", instructions),
                Map.of("role", "user", "content", pngImages.isEmpty() ? context : content)));
    var request =
        HttpRequest.newBuilder(
                URI.create(
                    model.endpoint()
                        + (model.id() == 0
                            ? env.getProperty("MODEL_COMPLETIONS_PATH", "/v1/chat/completions")
                            : "/v1/chat/completions")))
            .timeout(Duration.ofSeconds(env.getProperty("MODEL_TIMEOUT", Integer.class, 90)))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
    if (!model.key().isBlank()) request.header("Authorization", "Bearer " + model.key());
    var result = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
    if (result.statusCode() != 200) throw new IOException("模型不可用");
    var data = json.readTree(result.body());
    String text = data.at("/choices/0/message/content").asText("");
    if (text.isBlank()) throw new IOException("模型没有返回内容");
    return new Reply(text, data.get("usage"));
  }
}

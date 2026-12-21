package sspu.jyl.paperreader.service.agent;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import sspu.jyl.paperreader.domain.ModelChoice;

public interface AgentRuntime {
  interface Output {
    void append(String delta);

    void thinking(int characters, String publicSummary);
  }

  default Reply stream(
      ModelChoice model,
      String instructions,
      String context,
      java.util.List<String> pngImages,
      Output output)
      throws IOException, InterruptedException {
    return generate(model, instructions, context, pngImages);
  }

  record Reply(String content, JsonNode usage) {}

  default Reply generate(ModelChoice model, String instructions, String context)
      throws IOException, InterruptedException {
    return generate(model, instructions, context, java.util.List.of());
  }

  Reply generate(
      ModelChoice model, String instructions, String context, java.util.List<String> pngImages)
      throws IOException, InterruptedException;
}

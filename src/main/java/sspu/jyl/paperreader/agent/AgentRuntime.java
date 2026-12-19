package sspu.jyl.paperreader.agent;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;

public interface AgentRuntime {
  record Reply(String content, JsonNode usage) {}

  default Reply generate(Models.Choice model, String instructions, String context)
      throws IOException, InterruptedException {
    return generate(model, instructions, context, java.util.List.of());
  }

  Reply generate(
      Models.Choice model, String instructions, String context, java.util.List<String> pngImages)
      throws IOException, InterruptedException;
}

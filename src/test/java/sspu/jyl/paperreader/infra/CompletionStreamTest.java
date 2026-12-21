package sspu.jyl.paperreader.infra;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import sspu.jyl.paperreader.service.agent.AgentRuntime;

class CompletionStreamTest implements AgentRuntime.Output {
  private final StringBuilder preview = new StringBuilder();
  private final StringBuilder summary = new StringBuilder();
  private final CompletionStream stream = new CompletionStream(new ObjectMapper(), this);
  private int thinking;

  public void append(String text) {
    preview.append(text);
  }

  public void thinking(int count, String text) {
    thinking += count;
    summary.append(text);
  }

  private void chunk(String text) {
    stream.onNext("data: {\"choices\":[{\"delta\":{\"content\":\"" + text + "\"}}]}");
  }

  @Test
  void hidesSplitPrivateTagsAndKeepsPublicSummaryAndUsage() throws IOException {
    stream.onNext(
        """
        data: {"choices":[{"delta":{"reasoning_content":"abc","reasoning_summary":"Reading"}}]}
        """);
    chunk("a <thi");
    assertEquals("a ", preview.toString());
    chunk("nk>hidden</thi");
    chunk("nk>b < c");
    stream.onNext("data: {\"choices\":[{\"finish_reason\":\"stop\"}]}");
    stream.onNext("data: {\"choices\":[],\"usage\":{\"total_tokens\":42}}");
    var reply = stream.finish();
    assertEquals("a b < c", reply.content());
    assertEquals(reply.content(), preview.toString());
    assertEquals("Reading", summary.toString());
    assertEquals(9, thinking);
    assertEquals(42, reply.usage().path("total_tokens").asInt());
  }

  @Test
  void rejectsTruncatedAnswer() {
    chunk("partial");
    assertThrows(IOException.class, stream::finish);
  }

  @Test
  void rejectsUnclosedPrivateSection() {
    chunk("partial<think>hidden");
    stream.onNext("data: [DONE]");
    assertThrows(IOException.class, stream::finish);
    assertEquals("partial", preview.toString());
  }

  @Test
  void acceptsNonStreamingServerWithoutResending() throws IOException {
    stream.onNext(
        """
        {"choices":[{"message":{"content":"<think>hidden</think>hello"}}]}
        """);
    var reply = stream.finish();
    assertEquals("hello", reply.content());
    assertNull(reply.usage());
    assertEquals("hello", preview.toString());
  }

  @Test
  void rejectsEmptyResponse() {
    assertThrows(IOException.class, stream::finish);
  }
}

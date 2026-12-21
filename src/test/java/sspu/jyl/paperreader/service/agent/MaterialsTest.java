package sspu.jyl.paperreader.service.agent;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import sspu.jyl.paperreader.domain.RunState;

class MaterialsTest {
  @Test
  void externalSourcesAreCanonicalAndVersioned() {
    var entries =
        Materials.parseFeed(
            """
<feed>
<entry><id>https://arxiv.org/abs/2402.08954v1</id><title>A</title><summary>Test</summary></entry>
<entry><id>https://example.org/abs/2402.08954v1</id><title>B</title><summary>Other</summary></entry>
<entry><id>https://arxiv.org/abs/2402.08954</id><title>C</title><summary>Missing version</summary></entry>
</feed>
""");
    assertEquals(1, entries.size());
    assertEquals("A", entries.get(0).title());
  }

  @Test
  void onlyFailedOrCancelledAttemptsCanBeRetried() {
    assertTrue(RunState.NEW.mayStart());
    assertTrue(RunState.CANCELLED.mayStart());
    assertTrue(RunState.FAILED.mayStart());
    assertFalse(RunState.DONE.mayStart());
    assertFalse(RunState.RUNNING.mayStart());
  }
}

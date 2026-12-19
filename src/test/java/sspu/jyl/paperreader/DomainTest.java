package sspu.jyl.paperreader;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import sspu.jyl.paperreader.domain.*;
import sspu.jyl.paperreader.domain.DocumentView.*;

class DomainTest {
  DocumentView doc =
      new DocumentView(
          "HTML", "digest", List.of(new Block("p", "a😀 a", null), new Block("p", "end", null)));

  @Test
  void offsets() {
    assertEquals("a", doc.resolve(new Anchor("HTML", "digest", 0, 4, 0, 5, "a"), true));
    assertThrows(
        ResponseStatusException.class,
        () -> doc.resolve(new Anchor("HTML", "old", 0, 4, 0, 5, "a"), true));
    assertThrows(
        ResponseStatusException.class,
        () -> doc.resolve(new Anchor("HTML", "digest", 0, 3, 0, 4, "a"), true));
  }

  @Test
  void selectionBoundary() {
    var a = new Anchor("HTML", "digest", 0, 4, 1, 3, "a\nend");
    assertEquals(a.quote(), doc.resolve(a, false));
    assertThrows(ResponseStatusException.class, () -> doc.resolve(a, true));
  }

  @Test
  void grant() {
    assertFalse(new Grant(1, "PDF", "a", true).allows(1, "a"));
    assertFalse(new Grant(1, "PDF", "a", false).allows(2, "a"));
    assertFalse(new Grant(1, "PDF", "a", false).allows(1, "b"));
  }

  @Test
  void identity() {
    var m = SourceIdentity.arxiv("https://arxiv.org/pdf/2512.24601v3.pdf");
    assertTrue(m.matches());
    assertEquals("v3", m.group(2));
    assertFalse(SourceIdentity.arxiv("https://example.com/abs/2512.24601").matches());
  }
}

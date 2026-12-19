package sspu.jyl.paperreader.reading;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import sspu.jyl.paperreader.domain.DocumentView;

class ReadingTest {
  @Test
  void objectsRetainTextAndLocation() {
    var blocks =
        HtmlBlocks.extract(
            """
<article><h2>Results</h2><p>See Figure 1. Let <math alttext="x+y">xy</math> be the cost.</p>
<figure><img src="2402.08954v1/a.png"><figcaption>Figure 1. Test plot</figcaption></figure>
<table><tr><th>Group</th><th>Count</th></tr><tr><td>A</td><td>12</td></tr></table>
<script>untrusted()</script></article>
"""
                .getBytes(),
            "https://arxiv.org/abs/2402.08954v1");
    assertEquals(4, blocks.size());
    assertEquals("https://arxiv.org/html/2402.08954v1/a.png", blocks.get(2).image());
    assertTrue(blocks.get(3).text().contains("A | 12"));
    var f = blocks.get(1).formulas().get(0);
    var view = new DocumentView("HTML", "h", blocks);
    var formula = new DocumentView.Anchor("HTML", "h", 1, f.start(), 1, f.end(), "x+y");
    assertEquals("math", view.canonical(formula).kind());
    assertTrue(view.explanationContext(formula).contains("Results"));
    var fig =
        new DocumentView.Anchor(
            "HTML", "h", 2, 0, 2, blocks.get(2).text().length(), blocks.get(2).text());
    assertTrue(view.explanationContext(fig).contains("See Figure 1"));
    assertTrue(view.explanationContext(fig).contains("No image pixels"));
  }

  @Test
  void invalidRegionsAreRejected() {
    assertThrows(ResponseStatusException.class, () -> new DocumentView.Region(0, .8, 0, .5, 1, 1));
    assertThrows(ResponseStatusException.class, () -> new DocumentView.Region(0, 0, 0, 1, 1, 4));
  }
}

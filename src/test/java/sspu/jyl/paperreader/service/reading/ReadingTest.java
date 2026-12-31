package sspu.jyl.paperreader.service.reading;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import sspu.jyl.paperreader.domain.DocumentView;
import sspu.jyl.paperreader.domain.InvalidInput;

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
  void displayCorrectionsPreserveFormulaAnchors() {
    var blocks =
        HtmlBlocks.extract(
            """
            <article><p>See <math alttext="\\textsc{Table}\\,\\ref{tab:a},\\ref{tab:b}">
            <a class="ltx_ref"><span class="ltx_ref_tag">1</span></a>
            <a class="ltx_ref"><span class="ltx_ref_tag">2.1</span></a></math>.
            Then <math alttext="x\\ "></math> and <math alttext="\\ref{unknown}"></math>.</p></article>
            """
                .getBytes(),
            "https://arxiv.org/abs/2603.20105v1");
    var block = blocks.get(0);
    var formulas = block.formulas();
    assertEquals("\\textsc{Table}\\,{1},{2.1}", formulas.get(0).renderTex());
    assertEquals("x\\ ", formulas.get(1).renderTex());
    assertNull(formulas.get(2).renderTex());
    assertEquals(
        "See \\textsc{Table}\\,\\ref{tab:a},\\ref{tab:b}. Then x\\ and \\ref{unknown}.", block.text());
    for (var formula : formulas)
      assertEquals(formula.text(), block.text().substring(formula.start(), formula.end()));
  }

  @Test
  void ambiguousReferencesKeepSourceText() {
    var blocks =
        HtmlBlocks.extract(
            """
            <article><p>
            <math alttext="\\ref{a}"><a class="ltx_ref"><span class="ltx_ref_tag">?</span></a></math>
            <math alttext="\\ref{b}\\ref{c}">
            <a class="ltx_ref"><span class="ltx_ref_tag">5</span></a></math>
            </p></article>
            """
                .getBytes(),
            "https://arxiv.org/abs/2603.20105v1");
    var formulas = blocks.get(0).formulas();
    assertEquals(2, formulas.size());
    formulas.forEach(f -> assertNull(f.renderTex()));
  }

  @Test
  void tableCellsKeepLiteralPipesSpansAndCanonicalOffsets() {
    var block =
        HtmlBlocks.extract(
                """
                <article><figure class="ltx_table"><figcaption>Table 1</figcaption>
                <table><thead><tr><th colspan="3">Model | score</th></tr></thead>
                <tbody><tr><th rowspan="2">A😀</th><td></td><td><math alttext="x|y"></math></td></tr>
                <tr><td colspan="2" onclick="bad()">12<sup>*</sup></td></tr></tbody></table>
                </figure></article>
                """
                    .getBytes(),
                "https://arxiv.org/abs/2512.24601v3")
            .get(0);
    assertEquals("Table 1\nModel | score\nA😀 | | x|y\n12*", block.text());
    assertEquals("caption", block.layout().get(0).type());
    var table = block.layout().get(1);
    assertEquals("table", table.type());
    var header = table.children().get(0).children().get(0).children().get(0);
    assertEquals(3, header.colspan());
    assertEquals("Model | score", block.text().substring(header.start(), header.end()));
    var rows = table.children().get(1).children();
    var cells = rows.get(0).children();
    assertEquals(3, cells.size());
    assertEquals(2, cells.get(0).rowspan());
    assertEquals(cells.get(1).start(), cells.get(1).end());
    assertEquals(block.formulas().get(0).start(), cells.get(2).start());
    assertEquals(block.formulas().get(0).end(), cells.get(2).end());
    assertEquals("sup", rows.get(1).children().get(0).children().get(0).type());
    assertFalse(block.layout().toString().contains("bad()"));
  }

  @Test
  void algorithmsInOneFloatRemainSeparateWithoutRenumberingBlocks() {
    var blocks =
        HtmlBlocks.extract(
            """
            <article><figure class="ltx_table">
            <figure class="ltx_algorithm"><figcaption>Algorithm 1</figcaption>
            <div class="ltx_listingline"><span class="ltx_rule"> </span><span class="ltx_rule">
            </span><span class="ltx_text ltx_font_bold"
              style="--ltx-bg-color:#B3E9F3;--ltx-fg-color:url(bad)">return</span>
            <math alttext="x"></math></div></figure>
            <figure class="ltx_float_algorithm"><figcaption>Algorithm 2</figcaption>
            <div class="ltx_listingline"><span class="ltx_tag_listingline">1:</span>&emsp; if</div>
            </figure></figure><p>Next</p></article>
            """
                .getBytes(),
            "https://arxiv.org/abs/2512.24601v3");
    assertEquals(2, blocks.size());
    var block = blocks.get(0);
    assertEquals("table", block.kind());
    assertEquals("Algorithm 1\nreturn x\nAlgorithm 2\n1: if", block.text());
    assertEquals(2, block.layout().size());
    block.layout().forEach(a -> assertEquals("algorithm", a.type()));
    var line = block.layout().get(0).children().get(1);
    assertEquals("line", line.type());
    assertEquals(2, line.indent());
    var keyword = line.children().get(0);
    assertEquals("strong", keyword.type());
    assertEquals("#B3E9F3", keyword.background());
    assertNull(keyword.foreground());
    assertEquals("return x", block.text().substring(line.start(), line.end()));
    assertEquals(1, block.layout().get(1).children().get(1).indent());
  }

  @Test
  void equationTablesRetainTheNumberAndFormulaInsteadOfDataTableRoles() {
    var block =
        HtmlBlocks.extract(
                """
                <article><table class="ltx_equation ltx_eqn_table"><tr>
                <td></td><td><math alttext="x^2"></math></td><td class="ltx_eqn_eqno">(1)</td>
                </tr></table></article>
                """
                    .getBytes(),
                "https://arxiv.org/abs/2603.20105v1")
            .get(0);
    assertEquals("math", block.kind());
    var grid = block.layout().get(0);
    assertEquals("equation", grid.type());
    var row = grid.children().get(0).children().get(0);
    assertEquals("number", row.children().get(2).type());
    assertEquals("| x^2 | (1)", block.text());
  }

  @Test
  void invalidRegionsAreRejected() {
    assertThrows(InvalidInput.class, () -> new DocumentView.Region(0, .8, 0, .5, 1, 1));
    assertThrows(InvalidInput.class, () -> new DocumentView.Region(0, 0, 0, 1, 1, 4));
  }
}

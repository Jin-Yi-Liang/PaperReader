package sspu.jyl.paperreader.service.reading;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;
import sspu.jyl.paperreader.domain.DocumentView;
import sspu.jyl.paperreader.domain.DocumentView.Link;
import sspu.jyl.paperreader.domain.InvalidInput;

class ReadingTest {
  @Test
  void inlineTabularUsesClassesAndKeepsTextAndOffsets() {
    var table =
        HtmlBlocks.extract(
            """
            <article><figure class="ltx_table"><span class="ltx_tabular">
            <span class="ltx_tr"><span class="ltx_td"></span>
            <span class="ltx_td ltx_colspan_2">Group</span></span>
            <span class="ltx_tr"><span class="ltx_td ltx_rowspan_3">A</span>
            <span class="ltx_td" style="--ltx-bg-color:#112233;"><math alttext="x"></math></span>
            <span class="ltx_td ltx_colspan_99999">Z</span></span>
            </span></figure></article>
            """.getBytes(),
            "https://arxiv.org/html/example").get(0);
    assertEquals("Group A x Z", table.text());
    assertEquals(8, table.formulas().get(0).start());
    var grid = table.layout().get(0);
    assertEquals("table", grid.type());
    assertEquals(2, grid.children().size());
    var header = grid.children().get(0).children();
    assertEquals(0, header.get(0).end());
    assertEquals(2, header.get(1).colspan());
    var row = grid.children().get(1).children();
    assertEquals(3, row.get(0).rowspan());
    assertEquals("#112233", row.get(1).background());
    assertEquals(0, row.get(2).colspan());
  }

  @Test
  void standaloneDivTablesPreserveTheirOwnRowAndHeaderGroups() {
    var block =
        HtmlBlocks.extract(
            """
            <article><div class="ltx_tabular">
            <div class="ltx_thead"><div class="ltx_tr"><div class="ltx_th">Key</div></div></div>
            <div class="ltx_tbody"><div class="ltx_tr"><div class="ltx_td">Value</div></div></div>
            </div></article>
            """.getBytes(),
            "https://arxiv.org/html/example").get(0);
    assertEquals("table", block.kind());
    var groups = block.layout().get(0).children();
    assertEquals("thead", groups.get(0).type());
    assertEquals("th", groups.get(0).children().get(0).children().get(0).type());
    assertEquals("tbody", groups.get(1).type());
  }

  @Test
  void listLabelsKeepTheirOwnAnchorsAndOrdinaryItemsStayIntact() {
    var blocks =
        HtmlBlocks.extract(
            """
            <article><ol>
            <li id="item"><span class="ltx_tag_item">(iv)</span><div><p>First</p></div></li>
            <li><span class="ltx_tag_item">•</span><p>Second</p></li>
            <li>Plain <a href="#item">reference</a></li>
            </ol></article>
            """.getBytes(),
            "https://arxiv.org/html/example");
    assertEquals(5, blocks.size());
    assertEquals("itemLabel", blocks.get(0).layout().get(0).type());
    assertEquals("First", blocks.get(1).text());
    assertEquals("itemLabel", blocks.get(2).layout().get(0).type());
    assertTrue(blocks.get(4).layout().isEmpty());
    assertEquals(0, blocks.get(4).links().get(0).block());
  }

  @Test
  void citationsResolveInBothDirectionsWithoutChangingSourceOffsets() {
    var blocks =
        HtmlBlocks.extract(
            """
            <article><section id="S1"><h2>Introduction</h2>
            <p id="S1.p1">😀 <cite><a class="ltx_ref" href="#bib.bib1"> Roy <em>et al.</em> </a></cite>
            <math alttext="x+y"></math> <a href="#S1">§1</a></p></section>
            <ul class="ltx_biblist"><li class="ltx_bibitem" id="bib.bib1">
            <p>Roy <a href="https://doi.org/10.1/abc?x=1&amp;y=2">DOI</a></p>
            <p>Cited by <a href="#S1.p1">§1</a></p></li></ul></article>
            """
                .getBytes(),
            "https://arxiv.org/abs/2603.20105v1");
    assertEquals(4, blocks.size());
    var p = blocks.get(1);
    assertEquals("😀 Roy et al. x+y §1", p.text());
    assertEquals(List.of(new Link(3, 13, 2, null, null), new Link(18, 20, 0, null, null)), p.links());
    assertEquals(14, p.formulas().get(0).start());
    assertEquals(
        List.of(new Link(4, 7, null, null, "https://doi.org/10.1/abc?x=1&y=2")),
        blocks.get(2).links());
    assertEquals(List.of(new Link(9, 11, 1, null, null)), blocks.get(3).links());
  }

  @Test
  void referencesLocateNestedObjectsAndKeepCaptionLinks() {
    var blocks =
        HtmlBlocks.extract(
            """
            <article><p><a href="#F1">Fig</a> <a href="#algorithm2">Alg</a>
            <a href="https://arxiv.org/html/2512.24601v3#E2">Eq</a></p>
            <div id="F1"><figure class="ltx_table">
            <figure class="ltx_algorithm"><figcaption>Algorithm 1</figcaption></figure>
            <figure class="ltx_algorithm" id="algorithm2"><figcaption>Algorithm 2
            <a href="#E2">Eq</a></figcaption></figure></figure></div>
            <table class="ltx_eqn_table"><tbody><tr><td>first</td></tr></tbody>
            <tbody id="E2"><tr><td><math alttext="x^2"></math></td></tr></tbody></table></article>
            """
                .getBytes(),
            "https://arxiv.org/abs/2512.24601v3");
    var figure = blocks.get(1);
    assertEquals("Algorithm 1\nAlgorithm 2 Eq", figure.text());
    int second = figure.layout().get(1).start();
    int equation = blocks.get(2).formulas().get(0).start();
    assertEquals(
        List.of(
            new Link(0, 3, 1, null, null),
            new Link(4, 7, 1, second, null),
            new Link(8, 10, 2, equation, null)),
        blocks.get(0).links());
    assertEquals(List.of(new Link(24, 26, 2, equation, null)), figure.links());
  }

  @Test
  void onlyUnambiguousTargetsAndAbsoluteBibliographyUrlsAreLinked() {
    var blocks =
        HtmlBlocks.extract(
            """
            <base href="https://example.org/"><article>
            <p><a href="#missing">1</a> <a href="#dup">2</a> <a href="#">3</a>
            <a href="https://example.org/">4</a> <a href="#valid"> </a></p>
            <p id="dup">first</p><p id="dup">second</p><p id="valid">third</p>
            <li class="ltx_bibitem"><a href="javascript:void(0)">bad</a>
            <a href="data:text/html,bad">bad</a> <a href="//example.org">bad</a>
            <a href="relative.pdf">bad</a> <a href="http://foo:pwd@example.org">bad</a>
            <a href="https://bad host">bad</a> <a href="http://example.org:70000">bad</a>
            <a href="http://example.org/a#section">ok</a></li></article>
            """
                .getBytes(),
            "https://arxiv.org/abs/2512.24601v3");
    assertTrue(blocks.get(0).links().isEmpty());
    var bib = blocks.get(4);
    assertEquals(List.of(new Link(28, 30, null, null, "http://example.org/a#section")), bib.links());
  }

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

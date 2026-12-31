package sspu.jyl.paperreader.service.reading;

import static sspu.jyl.paperreader.domain.Checks.require;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import sspu.jyl.paperreader.domain.DocumentView.Block;
import sspu.jyl.paperreader.domain.DocumentView.Formula;

/** Extract semantic units from arXiv HTML. Never send untrusted markup to the client. */
final class HtmlBlocks {
  private final List<Block> blocks = new ArrayList<>();

  static List<Block> extract(byte[] data, String source) {
    var doc =
        Jsoup.parse(new String(data, StandardCharsets.UTF_8), source.replace("/abs/", "/html/"));
    var article = doc.selectFirst("article");
    require(article != null, "缺少正文");
    article
        .select("script,style,iframe,form,template,noscript,.ltx_role_footnote .ltx_note_mark")
        .remove();
    var reader = new HtmlBlocks();
    reader.collect(article);
    require(!reader.blocks.isEmpty(), "无法提取 HTML 正文");
    return reader.blocks;
  }

  // Walk containers in source order. Each subtree is consumed exactly once, including
  // paragraphs embedded in figures, nested lists and captions outside table elements.
  private void collect(Element parent) {
    String kind = parent.normalName();
    if (parent.hasClass("ltx_equation")
        || parent.hasClass("ltx_equationgroup")
        || parent.hasClass("ltx_eqn_table")) kind = "math";
    else if (parent.hasClass("ltx_table")
        || kind.equals("figure") && parent.selectFirst("table") != null) kind = "table";
    if (kind.equals("pre")) {
      String code = parent.wholeText().stripTrailing();
      if (!code.isBlank()) blocks.add(new Block("pre", code, null));
      return;
    }
    if (Set.of(
                "p",
                "figure",
                "table",
                "math",
                "h1",
                "h2",
                "h3",
                "h4",
                "h5",
                "h6",
                "dt",
                "figcaption",
                "address")
            .contains(kind)
        || parent.hasClass("ltx_authors")) {
      Content content = new Content();
      content.append(parent);
      emit(kind, content);
      return;
    }
    Content inline = new Content();
    for (Node node : parent.childNodes()) {
      if (node instanceof Element e
          && (e.isBlock() || e.is("math[display=block],.ltx_equation,.ltx_equationgroup"))) {
        emit(kind, inline);
        inline = new Content();
        collect(e);
      } else inline.append(node);
    }
    emit(kind, inline);
  }

  private void emit(String kind, Content c) {
    if (c.text.isEmpty() && c.images.isEmpty()) return;
    if (!c.images.isEmpty() && !kind.equals("table")) kind = "figure";
    if (c.formulas.size() == 1 && c.formulas.get(0).text().equals(c.text.toString())) kind = "math";
    blocks.add(
        new Block(
            kind,
            c.text.toString(),
            c.images.isEmpty() ? null : c.images.get(0),
            c.images,
            null,
            c.formulas));
  }

  private static final class Content {
    private static final Pattern REFERENCE = Pattern.compile("(?<!\\\\)\\\\ref\\{[^{}]+}");

    final StringBuilder text = new StringBuilder();
    final List<Formula> formulas = new ArrayList<>();
    final List<String> images = new ArrayList<>();
    boolean space, line;

    private static String renderTex(Element math, String latex, String text) {
      // strip() also trims the space of a final TeX control space.
      String tex = latex.endsWith("\\ ") ? text + " " : text;
      if (tex.contains("\\ref{")) {
        // Use only unambiguous numeric references, never source HTML or arbitrary TeX.
        var tags = math.select(".ltx_ref .ltx_ref_tag").stream().map(Element::text).toList();
        var refs = REFERENCE.matcher(tex);
        if (refs.results().count() == tags.size()
            && tags.stream().allMatch(tag -> tag.matches("[0-9]+(?:\\.[0-9]+)*"))) {
          var numbers = tags.iterator();
          tex = refs.replaceAll(match -> "{" + numbers.next() + "}");
        }
      }
      return text.equals(tex) ? null : tex;
    }

    void append(Node n) {
      if (n instanceof TextNode t) {
        write(t.getWholeText());
        return;
      }
      if (!(n instanceof Element e)) return;
      String tag = e.normalName();
      if (tag.equals("math")) {
        String latex = e.attr("alttext");
        if (latex.isBlank()) latex = e.select("annotation[encoding*=tex]").text();
        if (latex.isBlank()) {
          e.select("annotation,annotation-xml").remove();
          latex = e.text();
        }
        if (latex.isBlank()) return;
        String normalized = latex.strip().replaceAll("\\s+", " ");
        write(normalized);
        int end = text.length();
        formulas.add(
            new Formula(
                end - normalized.length(), end, normalized, renderTex(e, latex, normalized)));
        return;
      }
      if (tag.equals("img") || tag.equals("object")) {
        String url = e.absUrl(tag.equals("img") ? "src" : "data");
        if (url.startsWith("https://arxiv.org/html/")) images.add(url);
        String alt = e.attr("alt").strip();
        if (!alt.isEmpty() && !alt.equalsIgnoreCase("Refer to caption")) {
          write(alt);
          space = true;
        }
        return;
      }
      if (e.isBlock() || tag.equals("br")) line = true;
      if (tag.equals("tr")) {
        boolean first = true;
        for (Element cell : e.children()) {
          if (!first) {
            space = true;
            write("|");
            space = true;
          }
          first = false;
          for (Node part : cell.childNodes()) append(part);
        }
      } else for (Node child : e.childNodes()) append(child);
      if (e.isBlock()) line = true;
    }

    void write(String s) {
      for (int i = 0; i < s.length(); i++) {
        char c = s.charAt(i);
        if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
          space = true;
          continue;
        }
        if (!text.isEmpty() && (space || line)) text.append(line ? '\n' : ' ');
        space = false;
        line = false;
        text.append(c);
      }
    }
  }
}

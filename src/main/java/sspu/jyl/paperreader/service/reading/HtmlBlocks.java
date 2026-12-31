package sspu.jyl.paperreader.service.reading;

import static sspu.jyl.paperreader.domain.Checks.require;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import sspu.jyl.paperreader.domain.DocumentView.Block;
import sspu.jyl.paperreader.domain.DocumentView.Formula;
import sspu.jyl.paperreader.domain.DocumentView.Layout;
import sspu.jyl.paperreader.domain.DocumentView.Link;

/** Extract semantic units from arXiv HTML. Never send untrusted markup to the client. */
final class HtmlBlocks {
  private record Target(int block, int offset) {}

  private record Reference(int start, int end, URI href) {}

  private final List<Block> blocks = new ArrayList<>();
  private final Map<String, Target> targets = new HashMap<>();
  private final Map<Integer, List<Reference>> references = new HashMap<>();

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
    reader.references.forEach(reader::resolve);
    return reader.blocks;
  }

  private void target(Element e, int block, int offset) {
    String id = e.id();
    if (id.isBlank()) return;
    // A duplicate id cannot identify a unique destination.
    targets.put(id, targets.containsKey(id) ? null : new Target(block, offset));
  }

  private void reference(Element anchor, int start, int end) {
    String raw = anchor.attr("href").strip();
    String document = anchor.ownerDocument().location();
    if (raw.startsWith(document + "#")) raw = raw.substring(document.length());
    boolean internal = raw.startsWith("#");
    if (!internal
        && anchor.closest(".ltx_bibitem, .ltx_biblist, .ltx_bibliography, [role=doc-bibliography]")
            == null) return;
    URI href;
    try {
      href = URI.create(raw);
    } catch (IllegalArgumentException invalid) {
      return;
    }
    // Never promote a relative URL against the source page or trust its <base> tag.
    if (!internal) {
      String scheme = href.getScheme();
      if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) return;
      if (href.getHost() == null || href.getRawUserInfo() != null || href.getPort() > 65535) return;
    }
    references
        .computeIfAbsent(blocks.size(), ignored -> new ArrayList<>())
        .add(new Reference(start, end, href));
  }

  // Resolve forward citations only after all target blocks have their final indices.
  private void resolve(int index, List<Reference> refs) {
    List<Link> links = new ArrayList<>();
    for (var ref : refs) {
      if (!links.isEmpty() && ref.start < links.get(links.size() - 1).end()) continue;
      if (ref.href.isAbsolute()) {
        links.add(new Link(ref.start, ref.end, null, null, ref.href.toString()));
      } else {
        Target to = targets.get(ref.href.getFragment());
        if (to == null || (to.block == index && to.offset >= ref.start && to.offset < ref.end))
          continue;
        links.add(new Link(ref.start, ref.end, to.block, to.offset == 0 ? null : to.offset, null));
      }
    }
    if (links.isEmpty()) return;
    var b = blocks.get(index);
    blocks.set(
        index,
        new Block(
            b.kind(), b.text(), b.image(), b.images(), b.page(), b.formulas(), b.layout(), links));
  }

  // Walk containers in source order. Each subtree is consumed exactly once, including
  // paragraphs embedded in figures, nested lists and captions outside table elements.
  private void collect(Element parent) {
    String kind = parent.normalName();
    if (parent.hasClass("ltx_equation")
        || parent.hasClass("ltx_equationgroup")
        || parent.hasClass("ltx_eqn_table")) kind = "math";
    else if (parent.hasClass("ltx_table") || parent.hasClass("ltx_tabular")
        || kind.equals("figure") && parent.selectFirst("table") != null) kind = "table";
    if (kind.equals("pre")) {
      String code = parent.wholeText().stripTrailing();
      if (!code.isBlank()) {
        target(parent, blocks.size(), 0);
        blocks.add(new Block("pre", code, null));
      }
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
      boolean structured = kind.equals("table") || kind.equals("figure") || kind.equals("math");
      content.append(parent, structured ? content.layout : null);
      emit(kind, content);
      return;
    }
    int first = blocks.size();
    Content inline = new Content();
    for (Node node : parent.childNodes()) {
      if (node instanceof Element e
          && (e.isBlock() || e.is("math[display=block],.ltx_equation,.ltx_equationgroup"))) {
        // Keep the two saved block indices, but place a standalone list marker beside its body.
        if (kind.equals("li")
            && blocks.size() == first
            && !inline.text.isEmpty()
            && parent.firstElementChild().hasClass("ltx_tag_item")
            && inline.text.toString().equals(parent.firstElementChild().text()))
          inline.layout.add(new Layout("itemLabel", 0, inline.text.length(), 0, 0, 0, null, null, List.of()));
        emit(kind, inline);
        inline = new Content();
        collect(e);
      } else inline.append(node, null);
    }
    emit(kind, inline);
    // Sections, bibitems and similar containers can span several emitted blocks.
    if (blocks.size() > first) target(parent, first, 0);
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
            c.formulas,
            c.layout));
  }

  private final class Content {
    private static final Pattern REFERENCE = Pattern.compile("(?<!\\\\)\\\\ref\\{[^{}]+}");
    private static final Pattern COLOR =
        Pattern.compile("(?:^|;)\\s*--ltx-(fg|bg)-color:\\s*(#[0-9a-fA-F]{6})\\s*(?=;|$)");

    final StringBuilder text = new StringBuilder();
    final List<Formula> formulas = new ArrayList<>();
    final List<String> images = new ArrayList<>();
    final List<Layout> layout = new ArrayList<>();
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

    // Keep only structural roles. The browser builds fresh elements, never source HTML.
    private static String role(Element e) {
      if (e.hasClass("ltx_algorithm") || e.hasClass("ltx_float_algorithm")) return "algorithm";
      if (e.hasClass("ltx_listingline")) return "line";
      if (e.hasClass("ltx_tag_listingline")) return "lineNumber";
      if (e.hasClass("ltx_eqn_table")) return "equation";
      if (e.hasClass("ltx_eqn_row")) return "tr";
      if (e.hasClass("ltx_eqn_eqno")) return "number";
      if (e.hasClass("ltx_eqn_cell") && !e.normalName().equals("td")) return "td";
      // LaTeXML uses spans/divs for scaled or inline tables. Interpret their roles
      // without changing the source tags that determine persisted text separators.
      String tag = e.normalName();
      if (tag.equals("span") || tag.equals("div")) {
        if (e.hasClass("ltx_tabular")) return "table";
        for (String role : List.of("thead", "tbody", "tfoot", "tr", "th", "td")) {
          if (e.hasClass("ltx_" + role)) {
            tag = role;
            break;
          }
        }
      }
      return switch (tag) {
        case "table" -> e.hasClass("ltx_equation") || e.hasClass("ltx_equationgroup")
            ? "equation" : "table";
        case "figcaption" -> "caption";
        case "caption" -> "tableCaption";
        case "thead", "tbody", "tfoot", "th", "sub", "sup", "em", "code", "strong" -> tag;
        case "tr" -> e.attr("style").contains("--ltx-bg-color:") ? "shadedRow" : "tr";
        case "td" -> e.hasClass("ltx_align_left") ? "left"
            : e.hasClass("ltx_align_right") ? "right" : "td";
        default -> {
          if (e.hasClass("ltx_tag") || e.hasClass("ltx_font_bold") || e.normalName().equals("b"))
            yield "strong";
          if (e.hasClass("ltx_font_italic") || e.normalName().equals("i")) yield "em";
          if (e.hasClass("ltx_font_typewriter")) yield "code";
          yield null;
        }
      };
    }

    private static int indentation(Element line) {
      // algorithm2e uses a vertical rule per level, algorithmic uses em spaces after the number.
      int depth = line.select(".ltx_rule").size();
      if (depth == 0) {
        for (Node child : line.childNodes()) {
          if (child instanceof Element e && e.hasClass("ltx_tag_listingline")) continue;
          if (!(child instanceof TextNode t)) break;
          for (char c : t.getWholeText().toCharArray()) {
            if (c == '\u2003') depth++;
            else if (!Character.isWhitespace(c)) break;
          }
          if (!t.isBlank()) break;
        }
      }
      return Math.min(20, depth);
    }

    private static int span(Element cell, String name) {
      String value = cell.attr(name);
      if (value.isEmpty()) {
        String prefix = "ltx_" + name + "_";
        for (String token : cell.classNames())
          if (token.startsWith(prefix)) value = token.substring(prefix.length());
      }
      return value.matches("[1-9][0-9]{0,2}") && !value.equals("1") ? Integer.parseInt(value) : 0;
    }

    void append(Node n, List<Layout> parent) {
      if (n instanceof TextNode t) {
        write(t.getWholeText());
        return;
      }
      if (!(n instanceof Element e)) return;
      int before = text.length(), imageCount = images.size();
      appendElement(e, parent);
      if (before == text.length() && imageCount == images.size()) return;
      int start = contentStart(before);
      if (e.hasAttr("id")) target(e, blocks.size(), start);
      if (e.normalName().equals("a") && e.hasAttr("href") && start < text.length())
        reference(e, start, text.length());
    }

    // The separator emitted by write() at the start of a run belongs to the previous text.
    private int contentStart(int start) {
      return start < text.length() && Character.isWhitespace(text.charAt(start)) ? start + 1 : start;
    }

    private void appendElement(Element e, List<Layout> parent) {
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
      int start = text.length();
      if (parent == null && (e.hasClass("ltx_eqn_table") || e.hasClass("ltx_tabular"))) parent = layout;
      String type = parent == null ? null : role(e);
      String foreground = null, background = null;
      boolean nativeCell = tag.equals("th") || tag.equals("td") || e.hasClass("ltx_eqn_cell");
      boolean cell = nativeCell || e.hasClass("ltx_td") || e.hasClass("ltx_th");
      if (parent != null && (cell || (tag.equals("span") && e.hasClass("ltx_text")))) {
        var colors = COLOR.matcher(e.attr("style"));
        while (colors.find()) {
          if (colors.group(1).equals("fg")) foreground = colors.group(2);
          else background = colors.group(2);
        }
        if (!cell && "#808080".equals(foreground)) {
          foreground = null;
          type = "muted";
        }
        if (type == null && (foreground != null || background != null)) type = "span";
      }
      List<Layout> children = type == null ? parent : new ArrayList<>();
      // The old text format places separators between cells, never inside them.
      boolean block = !nativeCell && e.isBlock();
      if (block || tag.equals("br")) line = true;
      if (tag.equals("tr")) {
        boolean first = true;
        for (Element column : e.children()) {
          if (!first) {
            space = true;
            write("|");
            space = true;
          }
          first = false;
          append(column, children);
        }
      } else for (Node child : e.childNodes()) append(child, children);
      if (block) line = true;
      if (type == null) return;
      start = contentStart(start);
      if (start == text.length() && !cell && children.isEmpty()) return;
      parent.add(
          new Layout(
              type,
              start,
              text.length(),
              cell ? span(e, "colspan") : 0,
              cell ? span(e, "rowspan") : 0,
              type.equals("line") ? indentation(e) : 0,
              foreground,
              background,
              children));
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

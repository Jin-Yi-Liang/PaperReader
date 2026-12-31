package sspu.jyl.paperreader.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.*;
import java.util.regex.*;

/** Immutable text used by the browser, the locator validator and the agent. */
public record DocumentView(String fmt, String hash, List<Block> blocks) {
  public DocumentView {
    blocks = List.copyOf(blocks);
  }

  // Optional renderTex is display-only. Offsets and saved quotes always refer to text.
  public record Formula(
      int start, int end, String text, @JsonInclude(JsonInclude.Include.NON_NULL) String renderTex) {}

  // Either a destination in this document (offset defaults to zero), or a bibliography URL.
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record Link(int start, int end, Integer block, Integer offset, String url) {}

  // Only semantic roles, bounded dimensions and validated colors. Never source HTML or CSS.
  public record Layout(
      String type,
      int start,
      int end,
      @JsonInclude(JsonInclude.Include.NON_DEFAULT) int colspan,
      @JsonInclude(JsonInclude.Include.NON_DEFAULT) int rowspan,
      @JsonInclude(JsonInclude.Include.NON_DEFAULT) int indent,
      @JsonInclude(JsonInclude.Include.NON_NULL) String foreground,
      @JsonInclude(JsonInclude.Include.NON_NULL) String background,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Layout> children) {
    public Layout {
      children = List.copyOf(children);
    }
  }

  public record Block(
      String kind,
      String text,
      String image,
      List<String> images,
      Integer page,
      List<Formula> formulas,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Layout> layout,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Link> links) {
    public Block {
      images = List.copyOf(images);
      formulas = List.copyOf(formulas);
      layout = List.copyOf(layout);
      links = List.copyOf(links);
    }

    public Block(
        String kind,
        String text,
        String image,
        List<String> images,
        Integer page,
        List<Formula> formulas,
        List<Layout> layout) {
      this(kind, text, image, images, page, formulas, layout, List.of());
    }

    public Block(String kind, String text, String image) {
      this(kind, text, image, image == null ? List.of() : List.of(image), null, List.of(), List.of());
    }

    public static Block page(int page, String text) {
      return new Block("page", text, null, List.of(), page, List.of(), List.of());
    }
  }

  // Browser ranges and Java strings both count UTF-16 code units. End is exclusive.
  public record Region(int index, double x, double y, double width, double height, int pages) {
    public Region {
      check(
          index >= 0
              && pages >= 1
              && pages <= 3
              && x >= 0
              && y >= 0
              && width >= .01
              && height >= .01
              && x + width <= 1.00001
              && y + height <= 1.00001,
          "区域超出边界");
    }
  }

  public record Anchor(
      String fmt,
      String hash,
      int block,
      int start,
      int last,
      int end,
      String quote,
      String kind,
      Region region) {
    public Anchor(String fmt, String hash, int block, int start, int last, int end, String quote) {
      this(fmt, hash, block, start, last, end, quote, null, null);
    }
  }

  private static void check(boolean ok, String msg) {
    if (!ok) throw new InvalidInput(msg);
  }

  private static boolean boundary(String s, int i) {
    return i >= 0 && i <= s.length() && (i == s.length() || !Character.isLowSurrogate(s.charAt(i)));
  }

  public String resolve(Anchor a, boolean single) {
    check(a != null && fmt.equals(a.fmt) && hash.equals(a.hash), "原文版本已变化，请重新定位");
    check(
        a.block >= 0
            && a.last >= a.block
            && a.last < blocks.size()
            && (!single || a.last == a.block),
        "请在一个段落或同一页内选择");
    if (a.region != null) {
      Block b = blocks.get(a.block);
      Region r = a.region;
      check(
          a.last == a.block && a.start == 0 && a.end == b.text.length() && b.text.equals(a.quote),
          "对象位置无效");
      check(
          fmt.equals("PDF")
              ? r.index == 0 && a.block + r.pages <= blocks.size()
              : r.pages == 1 && r.index < b.images.size(),
          "图片不存在");
      return b.text;
    }
    var parts = new StringJoiner("\n");
    for (int i = a.block; i <= a.last; i++) {
      String text = blocks.get(i).text;
      check(!"PDF".equals(fmt) || !text.isBlank(), "此页没有可可靠定位的文字，请查看 PDF 原文");
      int start = i == a.block ? a.start : 0, end = i == a.last ? a.end : text.length();
      check(start <= end && boundary(text, start) && boundary(text, end), "位置无效");
      parts.add(text.substring(start, end));
    }
    String text = parts.toString();
    check(!text.isBlank() && text.equals(a.quote), "原文不匹配或无法可靠提取");
    if (a.kind != null)
      check(a.kind.equals(blocks.get(a.block).kind) || a.kind.equals(kindOf(a)), "对象类型与位置不匹配");
    return text;
  }

  private String kindOf(Anchor a) {
    Block b = blocks.get(a.block);
    if (a.block == a.last
        && b.formulas.stream().anyMatch(f -> f.start == a.start && f.end == a.end)) return "math";
    return b.kind;
  }

  public Anchor canonical(Anchor a) {
    resolve(a, false);
    return new Anchor(fmt, hash, a.block, a.start, a.last, a.end, a.quote, kindOf(a), a.region);
  }

  private static final Pattern LABEL =
      Pattern.compile(
          "(?i)\\b(?:fig(?:ure)?\\.?|table|eq(?:uation)?\\.?)\\s*[a-z]?\\d+(?:\\.\\d+)*\\b");

  private static String excerpt(String text) {
    return text.length() > 1500 ? text.substring(0, 1500) + " […]" : text;
  }

  /**
   * Limit object explanations to the selected object, section, adjacent prose and explicit
   * references.
   */
  public String explanationContext(Anchor a) {
    String text = resolve(a, true);
    Block b = blocks.get(a.block);
    if (a.region != null && b.page != null) {
      // Page text outside a crop is not part of the user's visual selection.
      return "PDF crop, pages "
          + b.page
          + "–"
          + (b.page + a.region.pages - 1)
          + ". Use only the selected area of each page.";
    }
    String kind = kindOf(a);
    StringBuilder context =
        new StringBuilder("Object type: ").append(kind).append("\nObject: ").append(text);
    if (a.region != null)
      context.append(
          "\nUse the attached crop(s) in page order. Do not infer any missing labels or cells.");
    else if (b.page != null)
      context
          .append("\nPDF page: ")
          .append(b.page)
          .append(". Text extraction only. Visual details are unavailable.");
    if (a.region == null && (!b.images.isEmpty() || kind.equals("figure")))
      context.append(
          "\n"
              + "No image pixels supplied. Explain only what is explicitly described in the caption"
              + " or text. Identify missing details.");
    if (kind.equals("math"))
      context.append("\nExplain variables, use and derivation only where supported.");
    if (kind.equals("table"))
      context.append("\nExplain columns and metrics. Missing cells must not be extrapolated.");
    if (!b.text.equals(text)) {
      String vicinity =
          b.text.substring(Math.max(0, a.start - 400), Math.min(b.text.length(), a.end + 400));
      context.append("\nContaining text: ").append(excerpt(vicinity));
    }
    if (b.page != null) return context.toString();
    Set<Integer> related = new LinkedHashSet<>();
    for (int i = a.block - 1; i >= 0; i--)
      if (blocks.get(i).kind.startsWith("h")) {
        related.add(i);
        break;
      }
    for (int direction : List.of(-1, 1)) {
      for (int i = a.block + direction; i >= 0 && i < blocks.size(); i += direction) {
        Block x = blocks.get(i);
        if (x.kind.startsWith("h")) break;
        if (x.kind.equals("p") || x.kind.equals("li")) {
          related.add(i);
          break;
        }
      }
    }
    Matcher label = LABEL.matcher(text);
    if (label.find() && Set.of("math", "figure", "table").contains(kind)) {
      Pattern ref = Pattern.compile(Pattern.quote(label.group()) + "\\b", Pattern.CASE_INSENSITIVE);
      for (int i = 0; i < blocks.size() && related.size() < 5; i++)
        if (i != a.block
            && blocks.get(i).kind.equals("p")
            && ref.matcher(blocks.get(i).text).find()) related.add(i);
    }
    for (int i : related)
      context.append("\nBlock ").append(i + 1).append(": ").append(excerpt(blocks.get(i).text));
    return context.toString();
  }
}

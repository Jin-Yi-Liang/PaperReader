package sspu.jyl.paperreader.service.reading;

import java.io.*;
import java.util.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import sspu.jyl.paperreader.domain.DocumentView.Block;

/** One pass through the page tree. Preserve empty pages so later offsets never shift. */
final class PdfBlocks extends PDFTextStripper {
  private final List<Block> pages = new ArrayList<>();
  private final StringWriter pageText = new StringWriter();

  private PdfBlocks(int count) {
    setSortByPosition(true);
    setLineSeparator("\n");
    for (int i = 1; i <= count; i++) pages.add(Block.page(i, ""));
  }

  static List<Block> extract(byte[] data) throws IOException {
    try (var doc = Loader.loadPDF(data)) {
      var reader = new PdfBlocks(doc.getNumberOfPages());
      if (doc.getCurrentAccessPermission().canExtractContent())
        reader.writeText(doc, reader.pageText);
      return reader.pages;
    }
  }

  @Override
  protected void writePage() throws IOException {
    pageText.getBuffer().setLength(0);
    super.writePage();
    String text = pageText.toString().strip();
    int page = getCurrentPageNo();
    if (text.codePoints().noneMatch(PdfBlocks::invalid))
      pages.set(page - 1, Block.page(page, text));
  }

  private static boolean invalid(int cp) {
    return cp == 0xFFFD
        || Character.getType(cp) == Character.PRIVATE_USE
        || Character.getType(cp) == Character.SURROGATE
        || (Character.isISOControl(cp) && !Character.isWhitespace(cp));
  }
}

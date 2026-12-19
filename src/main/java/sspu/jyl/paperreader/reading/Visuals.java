package sspu.jyl.paperreader.reading;

import static sspu.jyl.paperreader.infra.Database.require;

import java.awt.image.BufferedImage;
import java.io.*;
import java.net.URI;
import java.util.*;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.domain.DocumentView;
import sspu.jyl.paperreader.domain.DocumentView.*;
import sspu.jyl.paperreader.infra.Remote;

/**
 * Render only source-controlled images or pages. The browser never supplies an image URL or file
 * path.
 */
@RestController
public record Visuals(Documents docs, Remote remote) {
  @GetMapping(value = "/api/read/{id}/image", produces = "image/png")
  public byte[] preview(
      @RequestAttribute long uid,
      @PathVariable long id,
      @RequestParam String fmt,
      @RequestParam String hash,
      @RequestParam int block,
      @RequestParam int index)
      throws IOException {
    var doc = docs.read(uid, id, fmt);
    require(doc.hash().equals(hash), "资源已更新");
    return render(uid, id, doc, block, index, null);
  }

  public byte[] render(long uid, long id, DocumentView doc, int block, int index, Region area)
      throws IOException {
    require(block >= 0 && block < doc.blocks().size(), "位置无效");
    var asset = docs.asset(uid, id, doc.fmt());
    require(doc.hash().equals(asset.get("hash")), "来源已变化");
    BufferedImage image;
    if (doc.fmt().equals("PDF")) {
      try (var pdf = Loader.loadPDF(docs.bytes(asset))) {
        var page = pdf.getPage(block);
        var rect = page.getCropBox();
        float scale = Math.min(2f, 1800f / Math.max(rect.getWidth(), rect.getHeight()));
        image = new PDFRenderer(pdf).renderImage(block, scale);
      }
    } else {
      var urls = doc.blocks().get(block).images();
      require(index >= 0 && index < urls.size(), "图片不存在");
      URI uri = URI.create(urls.get(index)).normalize();
      require(
          "https".equals(uri.getScheme())
              && "arxiv.org".equals(uri.getHost())
              && uri.getPort() == -1
              && uri.getPath().startsWith("/html/")
              && uri.getUserInfo() == null,
          "图片源无效");
      byte[] bytes = remote.fetch(uri.toASCIIString());
      try (var stream = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
        var readers = ImageIO.getImageReaders(stream);
        require(readers.hasNext(), "无法提取该图片，请在 PDF 原页定位");
        var reader = readers.next();
        try {
          reader.setInput(stream);
          require((long) reader.getWidth(0) * reader.getHeight(0) <= 12000000, "图片过大，请使用 PDF 原页");
          image = reader.read(0);
        } finally {
          reader.dispose();
        }
      }
    }
    if (area != null) {
      int w = image.getWidth(),
          h = image.getHeight(),
          x = (int) (w * area.x()),
          y = (int) (h * area.y());
      image =
          image.getSubimage(
              x,
              y,
              Math.min(w - x, Math.max(1, (int) (w * area.width()))),
              Math.min(h - y, Math.max(1, (int) (h * area.height()))));
    }
    var out = new ByteArrayOutputStream();
    ImageIO.write(image, "png", out);
    require(out.size() <= 6000000, "图片过大，请缩小选区");
    return out.toByteArray();
  }
}

package sspu.jyl.paperreader.service.library;

import static sspu.jyl.paperreader.domain.Checks.*;

import java.io.IOException;
import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import sspu.jyl.paperreader.domain.SourceIdentity;
import sspu.jyl.paperreader.infra.Remote;
import sspu.jyl.paperreader.infra.Storage;

/** The outbound adapter has no database, session or model access. */
@Component
record SourceFetcher(Remote net, Environment env) {
  record Download(
      SourceIdentity source,
      String title,
      List<String> authors,
      String doi,
      String journal,
      byte[] directPdf) {}

  Download download(String input) throws IOException {
    var m = SourceIdentity.arxiv(input);
    if (!m.matches()) {
      URI uri;
      try {
        uri = URI.create(input).normalize();
      } catch (Exception e) {
        throw new IOException();
      }
      require(
          "https".equals(uri.getScheme())
              && uri.getHost() != null
              && Arrays.asList(env.getProperty("PDF_HOSTS", "").split(",")).contains(uri.getHost())
              && uri.getUserInfo() == null
              && uri.getPort() == -1
              && uri.getFragment() == null
              && uri.getQuery() == null
              && uri.getPath().endsWith(".pdf"),
          "仅支持 arXiv 或允许域名的 HTTPS PDF 直链（不含查询参数）");
      String url = uri.toASCIIString();
      byte[] b = net.fetch(url);
      ImportService.pdf(b);
      return new Download(
          new SourceIdentity("URL", Storage.hash(url.getBytes()), Storage.hash(b), url),
          uri.getPath().substring(uri.getPath().lastIndexOf('/') + 1),
          List.of(),
          "",
          "",
          b);
    }
    String id = m.group(1), v = m.group(2), base = "https://arxiv.org/";
    if (v != null) v = v.toLowerCase(Locale.ROOT);
    var abs = Jsoup.parse(net.text(base + "abs/" + id + (v == null ? "" : v)));
    if (v == null) {
      var versions =
          Pattern.compile("\\[(v\\d+)\\]").matcher(abs.select(".submission-history").text());
      while (versions.find()) v = versions.group(1);
    }
    require(
        v != null && abs.select(".submission-history").text().contains("[" + v + "]"),
        "未找到 arXiv 版本");
    String ref = id + v;
    return new Download(
        new SourceIdentity("ARXIV", id, v, base + "abs/" + ref),
        valid(abs.select("meta[name=citation_title]").attr("content"), 2000),
        abs.select("meta[name=citation_author]").eachAttr("content"),
        abs.select("meta[name=citation_doi]").attr("content"),
        abs.select("td.jref").text(),
        null);
  }

  byte[] fetchFormat(SourceIdentity source, String fmt) throws IOException {
    require("ARXIV".equals(source.platform()), "仅 arXiv 可补充格式");
    String ref = source.nativeId() + source.version();
    if ("PDF".equals(fmt)) {
      byte[] pdf = net.fetch("https://arxiv.org/pdf/" + ref);
      ImportService.pdf(pdf);
      return pdf;
    }
    require("HTML".equals(fmt), "无效格式");
    byte[] html = net.fetch("https://arxiv.org/html/" + ref);
    require(
        !Jsoup.parse(new String(html, java.nio.charset.StandardCharsets.UTF_8))
            .select("article p")
            .text()
            .isBlank(),
        "没有可读的原生 HTML");
    return html;
  }
}

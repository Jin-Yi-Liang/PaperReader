package sspu.jyl.paperreader.library;

import static sspu.jyl.paperreader.infra.Database.*;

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
      Map<String, byte[]> assets) {}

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
      Importer.pdf(b);
      return new Download(
          new SourceIdentity("URL", Storage.hash(url.getBytes()), Storage.hash(b), url),
          uri.getPath().substring(uri.getPath().lastIndexOf('/') + 1),
          List.of(),
          "",
          "",
          Map.of("PDF", b));
    }
    String id = m.group(1), v = m.group(2), base = "https://arxiv.org/";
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
    var data = new LinkedHashMap<String, byte[]>();
    try {
      byte[] html = net.fetch(base + "html/" + ref);
      if (!Jsoup.parse(new String(html)).select("article p").isEmpty()) data.put("HTML", html);
    } catch (IOException ignored) {
    }
    try {
      byte[] b = net.fetch(base + "pdf/" + ref);
      Importer.pdf(b);
      data.put("PDF", b);
    } catch (IOException ignored) {
    }
    require(!data.isEmpty(), "未取得该版本的 HTML 或 PDF");
    return new Download(
        new SourceIdentity("ARXIV", id, v, base + "abs/" + ref),
        valid(abs.select("meta[name=citation_title]").attr("content"), 2000),
        abs.select("meta[name=citation_author]").eachAttr("content"),
        abs.select("meta[name=citation_doi]").attr("content"),
        abs.select("td.jref").text(),
        data);
  }
}

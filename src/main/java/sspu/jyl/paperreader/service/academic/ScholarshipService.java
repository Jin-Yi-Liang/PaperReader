package sspu.jyl.paperreader.service.academic;

import static sspu.jyl.paperreader.domain.Checks.*;

import com.fasterxml.jackson.databind.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.dao.ScholarshipDao;
import sspu.jyl.paperreader.infra.Remote;
import sspu.jyl.paperreader.service.Transactions;
import sspu.jyl.paperreader.service.identity.AccountService;
import sspu.jyl.paperreader.service.reading.DocumentService;

@Service
public record ScholarshipService(
    ScholarshipDao dao,
    Transactions tx,
    AccountService accounts,
    Remote net,
    DocumentService docs,
    ObjectMapper json) {
  public List<Map<String, Object>> blog() {
    return dao.listBlog();
  }

  public Map<String, Object> detail(long id) {
    return dao.blog(id);
  }

  public record Post(String title, String body) {}

  public void publish(long uid, Post p) {
    accounts.checkAdmin(uid);
    dao.publish(uid, valid(p.title, 200), valid(p.body, 60000));
  }

  static String norm(String s) {
    return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
  }

  static String encode(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8);
  }

  public Map<String, Object> lookup(long uid, long id) {
    var item = docs.item(uid, id);
    Long p = (Long) item.get("paper");
    String title = (String) item.get("title");
    if (p == null) return Map.of("status", "私人文件不向外部服务发送标题");
    var forums = new ArrayList<Map<String, String>>();
    String crossrefStatus = "";
    String openReviewStatus = "";
    try {
      var works =
          json.readTree(
                  net.text("https://api.crossref.org/works?rows=4&query.title=" + encode(title)))
              .at("/message/items");
      for (var w : works)
        if (norm(title).equals(norm(w.at("/title/0").asText()))) {
          String venue = w.at("/container-title/0").asText(), doi = w.path("DOI").asText();
          if (venue.isBlank() || doi.isBlank() || doi.length() > 400) continue;
          tx.atomic(
              () -> {
                dao.lockPaper(p, title);
                dao.recordDoi(p, doi);
                String url = "https://doi.org/" + doi;
                if (dao.publication(p, url).isEmpty())
                  dao.addPublication(
                      p, venue + " " + w.at("/published/date-parts/0/0").asText(), url);
                return null;
              });
          break;
        }
    } catch (Exception e) {
      crossrefStatus = "Crossref 暂不可用";
    }
    try {
      String base = "https://api2.openreview.net/notes";
      var matches =
          json.readTree(net.text(base + "/search?limit=10&term=" + encode(title))).path("notes");
      for (var n : matches)
        if (OpenReview.submission(n)
            && norm(title).equals(norm(n.at("/content/title/value").asText()))) {
          String forum = n.path("forum").asText();
          forums.add(
              Map.of(
                  "url",
                  "https://openreview.net/forum?id=" + encode(forum),
                  "venue",
                  n.at("/content/venue/value").asText("OpenReview")));
          try {
            var notes = json.readTree(net.text(base + "?forum=" + encode(forum))).path("notes");
            var reviews = OpenReview.reviews(forum, notes);
            String url = "https://openreview.net/forum?id=" + encode(forum) + "&noteId=";
            tx.atomic(
                () -> {
                  dao.lockPaper(p, title);
                  dao.removeForumReviews(p, url);
                  for (var entry : reviews) {
                    long review = dao.addReview(p, entry.text(), url + encode(entry.id()));
                    for (var reply : entry.replies())
                      dao.addResponse(review, reply.text(), url + encode(reply.id()));
                  }
                  return null;
                });
          } catch (Exception e) {
            openReviewStatus = "OpenReview 详情暂不可用，请查看公开论坛。";
          }
          if (forums.size() >= 3) break;
        }
    } catch (Exception e) {
      openReviewStatus = "OpenReview 暂不可用";
    }
    return Map.of(
        "forums",
        forums,
        "status",
        String.join(" · ", java.util.stream.Stream.of(crossrefStatus, openReviewStatus)
            .filter(status -> !status.isEmpty()).toList()),
        "crossrefStatus",
        crossrefStatus,
        "openReviewStatus",
        openReviewStatus,
        "publications",
        dao.publications(p),
        "reviews",
        dao.reviews(p),
        "responses",
        dao.responses(p));
  }
}

package sspu.jyl.paperreader.academic;

import static sspu.jyl.paperreader.infra.Database.*;

import com.fasterxml.jackson.databind.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.infra.*;
import sspu.jyl.paperreader.reading.Documents;

@RestController
@RequestMapping("/api")
public record Scholarship(Database db, Remote net, Documents docs, ObjectMapper json) {
  @GetMapping("/blog")
  public Object blog() {
    return db.rows(
        "select b.id,b.title,b.created,a.username,left(b.body,140) excerpt,"
            + "char_length(b.body)>140 truncated from blog b join account a on a.id=b.uid"
            + " order by b.id desc");
  }

  @GetMapping("/blog/{id}")
  public Object detail(@PathVariable long id) {
    return db.one(
        "select b.id,b.title,b.created,a.username,b.body from blog b join account a on"
            + " a.id=b.uid where b.id=?",
        id);
  }

  public record Post(String title, String body) {}

  @PostMapping("/blog")
  public void publish(@RequestAttribute long uid, @RequestBody Post p) {
    db.checkAdmin(uid);
    db.exec(
        "insert into blog(uid,title,body) values(?,?,?)",
        uid,
        valid(p.title, 200),
        valid(p.body, 60000));
  }

  static String norm(String s) {
    return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
  }

  static String encode(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8);
  }

  @GetMapping("/academic/{id}")
  public Object lookup(@RequestAttribute long uid, @PathVariable long id) {
    var item = docs.item(uid, id);
    Object p = item.get("paper");
    String title = (String) item.get("title");
    if (p == null) return Map.of("status", "私人文件不向外部服务发送标题");
    var forums = new ArrayList<Map<String, String>>();
    List<String> errors = new ArrayList<>();
    try {
      var works =
          json.readTree(
                  net.text("https://api.crossref.org/works?rows=4&query.title=" + encode(title)))
              .at("/message/items");
      for (var w : works)
        if (norm(title).equals(norm(w.at("/title/0").asText()))) {
          String venue = w.at("/container-title/0").asText(), doi = w.path("DOI").asText();
          if (venue.isBlank() || doi.isBlank() || doi.length() > 400) continue;
          db.atomic(
              () -> {
                db.one(
                    "select id from paper where id=? and active and title=? for update", p, title);
                db.exec("insert ignore into identifier values(?,'DOI',?)", p, doi);
                String url = "https://doi.org/" + doi;
                if (db.rows("select id from publication where paper=? and url=?", p, url).isEmpty())
                  db.exec(
                      "insert into publication(paper,venue,url) values(?,?,?)",
                      p,
                      venue + " " + w.at("/published/date-parts/0/0").asText(),
                      url);
                return null;
              });
          break;
        }
    } catch (Exception e) {
      errors.add("Crossref 暂不可用");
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
            db.atomic(
                () -> {
                  db.one(
                      "select id from paper where id=? and active and title=? for update",
                      p,
                      title);
                  db.exec(
                      "delete from review where paper=? and left(url,char_length(?))=?",
                      p,
                      url,
                      url);
                  for (var entry : reviews) {
                    long review =
                        db.insert(
                            "insert into review(paper,body,url) values(?,?,?)",
                            p,
                            entry.text(),
                            url + encode(entry.id()));
                    for (var reply : entry.replies())
                      db.exec(
                          "insert into response(review,body,url) values(?,?,?)",
                          review,
                          reply.text(),
                          url + encode(reply.id()));
                  }
                  return null;
                });
          } catch (Exception e) {
            if (errors.stream().noneMatch(x -> x.startsWith("OpenReview")))
              errors.add("OpenReview 详情暂不可用，请查看公开论坛。");
          }
          if (forums.size() >= 3) break;
        }
    } catch (Exception e) {
      errors.add("OpenReview 暂不可用");
    }
    return Map.of(
        "forums",
        forums,
        "status",
        String.join(" · ", errors),
        "publications",
        db.rows("select * from publication where paper=?", p),
        "reviews",
        db.rows("select * from review where paper=?", p),
        "responses",
        db.rows("select s.* from response s join review r on s.review=r.id where r.paper=?", p));
  }
}

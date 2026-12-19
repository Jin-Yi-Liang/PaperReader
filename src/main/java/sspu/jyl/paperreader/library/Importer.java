package sspu.jyl.paperreader.library;

import static sspu.jyl.paperreader.infra.Database.*;

import java.io.*;
import org.apache.pdfbox.Loader;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import sspu.jyl.paperreader.domain.SourceIdentity;
import sspu.jyl.paperreader.infra.*;

@RestController
@RequestMapping("/api")
public record Importer(Database db, Storage files, SourceFetcher fetcher) {
  public static void pdf(byte[] b) throws IOException {
    require(b.length > 5 && new String(b, 0, 5).equals("%PDF-"), "不是 PDF 文件");
    try (var p = Loader.loadPDF(b)) {
      require(!p.isEncrypted() && p.getNumberOfPages() > 0, "无法读取加密或空白文件");
    }
  }

  @PostMapping("/upload")
  public long upload(@RequestAttribute long uid, @RequestParam MultipartFile file)
      throws IOException {
    byte[] b = file.getBytes();
    pdf(b);
    return db.atomic(
        () -> {
          long id =
              db.insert(
                  "insert into personal(uid,title,storage_key,hash) values(?,?,?,?)",
                  uid,
                  valid(file.getOriginalFilename(), 500),
                  files.put("private/" + uid, b),
                  Storage.hash(b));
          return db.insert("insert into item(uid,personal) values(?,?)", uid, id);
        });
  }

  @GetMapping("/imports")
  public Object history(@RequestAttribute long uid) {
    return db.rows(
        "select id,input,status,paper,source,created from import_task where uid=? order by id desc"
            + " limit 30",
        uid);
  }

  public record Request(String input) {}

  @PostMapping("/import")
  public long bring(@RequestAttribute long uid, @RequestBody Request req) throws IOException {
    String input = valid(req.input, 2048);
    long task =
        db.insert("insert into import_task(uid,input,status) values(?,?,'RUNNING')", uid, input);
    try {
      var ref = SourceIdentity.arxiv(input);
      if (ref.matches() && ref.group(2) != null) {
        var existing =
            db.rows(
                "select id,paper from source where platform='ARXIV' and native_id=? and version=?",
                ref.group(1),
                ref.group(2));
        if (!existing.isEmpty())
          return db.atomic(
              () -> {
                long p = num(existing.get(0), "paper");
                long result = attach(uid, p);
                db.exec(
                    "update import_task set status='DONE',paper=?,source=? where id=?",
                    p,
                    existing.get(0).get("id"),
                    task);
                return result;
              });
      }
      var d = fetcher.download(input);
      try {
        return db.atomic(() -> save(uid, task, d));
      } catch (DuplicateKeyException race) {
        return db.atomic(() -> save(uid, task, d));
      }
    } catch (Exception e) {
      db.exec("update import_task set status='FAILED' where id=?", task);
      throw e;
    }
  }

  long save(long uid, long task, SourceFetcher.Download d) {
    var s = d.source();
    var rows =
        db.rows(
            "select * from source where platform=? and native_id=? and version=?",
            s.platform(),
            s.nativeId(),
            s.version());
    long pid, sid;
    if (rows.isEmpty()) {
      pid = db.insert("insert into paper(title) values(?)", d.title());
      sid =
          db.insert(
              "insert into source(paper,platform,native_id,version,url) values(?,?,?,?,?)",
              pid,
              s.platform(),
              s.nativeId(),
              s.version(),
              s.url());
      int n = 0;
      for (String a : d.authors()) db.exec("insert into author values(?,?,?)", pid, ++n, a);
      if (!d.doi().isBlank()) db.exec("insert into identifier values(?,'DOI',?)", pid, d.doi());
      if (!d.journal().isBlank())
        db.exec(
            "insert into publication(paper,venue,url) values(?,?,?)", pid, d.journal(), s.url());
      for (var a : d.assets().entrySet())
        db.exec(
            "insert into asset values(?,?,?,?)",
            pid,
            a.getKey(),
            files.put("shared/" + pid, a.getValue()),
            Storage.hash(a.getValue()));
    } else {
      pid = num(rows.get(0), "paper");
      sid = num(rows.get(0), "id");
    }
    db.exec("update import_task set status='DONE',paper=?,source=? where id=?", pid, sid, task);
    return attach(uid, pid);
  }

  @PostMapping("/join/{paper}")
  public long join(@RequestAttribute long uid, @PathVariable long paper) {
    return db.atomic(() -> attach(uid, paper));
  }

  long attach(long u, long p) {
    db.one("select id from paper where id=? and active for share", p);
    db.exec("insert into item(uid,paper) values(?,?) on duplicate key update id=id", u, p);
    return num(db.one("select id from item where uid=? and paper=? for share", u, p), "id");
  }
}

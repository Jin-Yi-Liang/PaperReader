package sspu.jyl.paperreader.library;

import static sspu.jyl.paperreader.infra.Database.*;

import java.io.*;
import org.apache.pdfbox.Loader;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import sspu.jyl.paperreader.infra.*;

@RestController
@RequestMapping("/api")
public record Importer(Database db, Storage files, ImportTransfers transfers) {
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
      var transfer = transfers.start(input);
      var edition = transfer.first().join();
      long item =
          db.atomic(
              () -> {
                db.lock(uid);
                long id = attach(uid, edition.paper());
                db.exec(
                    "update import_task set paper=?,source=? where id=?",
                    edition.paper(),
                    edition.source(),
                    task);
                return id;
              });
      transfer
          .finished()
          .thenAccept(
              status ->
                  db.exec(
                      "update import_task set status=? where id=? and status='RUNNING'",
                      status,
                      task));
      return item;
    } catch (Exception e) {
      db.exec("update import_task set status='FAILED' where id=?", task);
      if (e instanceof java.util.concurrent.CompletionException) throw new IOException(e);
      throw e;
    }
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

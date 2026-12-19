package sspu.jyl.paperreader.library;

import static sspu.jyl.paperreader.infra.Database.*;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import sspu.jyl.paperreader.infra.*;

@RestController
@RequestMapping("/api/admin")
public record Administration(Database db, Storage files) {
  private static final String PREVIEW = "paperreader.delete.preview";

  record Impact(
      long id,
      int revision,
      int items,
      int assets,
      long enhancements,
      long references,
      long runFiles) {}

  record Preview(Impact impact, String token, List<Long> itemIds) {}

  private long countFor(String table, long id) {
    return num(
        db.one(
            "select count(*) n from " + table + " r join item i on i.id=r.item where i.paper=?",
            id),
        "n");
  }

  private Preview previewLocked(long id) {
    var paper = db.one("select revision from paper where id=? for update", id);
    var items =
        db.rows("select id from item where paper=? order by id for update", id).stream()
            .map(i -> num(i, "id"))
            .toList();
    long enhancements =
        countFor("progress", id)
            + countFor("annotation", id)
            + countFor("note", id)
            + countFor("translation", id);
    long references = countFor("conversation_resource", id) + countFor("task_resource", id);
    long runs =
        num(
            db.one(
                """
select count(*) n from run_file f
join agent_run r on r.id=f.run_id
where exists (select 1 from task_resource t join item i on i.id=t.item where t.task=r.task and i.paper=?)
""",
                id),
            "n");
    var impact =
        new Impact(
            id,
            (int) paper.get("revision"),
            items.size(),
            db.rows("select fmt from asset where paper=?", id).size(),
            enhancements,
            references,
            runs);
    return new Preview(impact, UUID.randomUUID().toString(), items);
  }

  @PostMapping("/{id}/preview")
  public Object preview(@RequestAttribute long uid, @PathVariable long id, HttpSession session) {
    db.checkAdmin(uid);
    Preview p = db.atomic(() -> previewLocked(id));
    session.setAttribute(PREVIEW, p);
    return Map.of("token", p.token, "impact", p.impact);
  }

  @PostMapping("/{id}")
  public void mutate(
      @RequestAttribute long uid,
      @PathVariable long id,
      @RequestParam String action,
      @RequestParam String reason,
      @RequestParam(defaultValue = "") String token,
      @RequestParam(defaultValue = "") String title,
      @RequestParam(required = false) MultipartFile file,
      HttpSession session)
      throws IOException {
    db.checkAdmin(uid);
    String why = valid(reason, 1000);
    byte[] data = file == null ? null : file.getBytes();
    if (data != null) Importer.pdf(data);
    db.atomic(
        () -> {
          var paper = db.one("select title from paper where id=? for update", id);
          String before = (String) paper.get("title");
          String after = before, oldDigest = null, newDigest = null;
          var items = db.rows("select id from item where paper=? order by id for update", id);
          if (action.equals("DELETE")) {
            Preview actual = previewLocked(id);
            require(
                session.getAttribute(PREVIEW) instanceof Preview prior
                    && prior.token.equals(token)
                    && prior.impact.equals(actual.impact)
                    && prior.itemIds.equals(actual.itemIds),
                "影响范围可能已变化，请重新预览删除");
            session.removeAttribute(PREVIEW);
          }
          if (Set.of("DELETE", "DISABLE", "REPLACE").contains(action)) {
            for (var item : items) Library.invalidate(db, num(item, "id"), action.equals("DELETE"));
          }
          switch (action) {
            case "DELETE" -> {
              db.exec(
                  "insert into cleanup(storage_key) select storage_key from asset where paper=?",
                  id);
              db.exec("delete from paper where id=?", id);
              after = null;
            }
            case "DISABLE", "ENABLE" ->
                db.exec(
                    "update paper set active=?,revision=revision+1 where id=?",
                    action.equals("ENABLE"),
                    id);
            case "EDIT" -> {
              after = valid(title, 2000);
              db.exec("update paper set title=?,revision=revision+1 where id=?", after, id);
              if (!before.equals(after)) {
                // Title-based matches must not outlive a corrected title.
                db.exec("delete from review where paper=?", id);
                db.exec(
                    "delete from publication where paper=? and url like 'https://doi.org/%'", id);
                db.exec(
                    "delete from publication where paper=? and url like 'https://openreview.net/%'",
                    id);
              }
            }
            case "REPLACE" -> {
              require(data != null, "缺少 PDF");
              // A URL revision contains the digest itself. Replacing it would violate its source
              // identity.
              require(
                  !db.rows("select id from source where paper=? and platform='ARXIV'", id)
                      .isEmpty(),
                  "普通直链内容变化时请重新导入新版本");
              var previous =
                  db.rows("select hash,storage_key from asset where paper=? and fmt='PDF'", id);
              if (!previous.isEmpty()) {
                oldDigest = (String) previous.get(0).get("hash");
                db.exec(
                    "insert into cleanup(storage_key) values(?)",
                    previous.get(0).get("storage_key"));
              }
              newDigest = Storage.hash(data);
              db.exec(
                  "replace into asset values(?,'PDF',?,?)",
                  id,
                  files.put("shared/" + id, data),
                  newDigest);
              db.exec("update paper set revision=revision+1 where id=?", id);
            }
            default -> require(false, "未知操作");
          }
          db.exec(
              "insert into"
                  + " audit(uid,action,target,reason,title_before,title_after,hash_before,hash_after,affected_items)"
                  + " values(?,?,?,?,?,?,?,?,?)",
              uid,
              action,
              id,
              why,
              before,
              after,
              oldDigest,
              newDigest,
              items.size());
          return null;
        });
  }

  @GetMapping("/audit")
  public Object audit(@RequestAttribute long uid) {
    db.checkAdmin(uid);
    return Map.of(
        "events",
        db.rows("select * from audit order by id desc"),
        "pending",
        db.rows("select attempts,count(*) total from cleanup group by attempts"));
  }
}

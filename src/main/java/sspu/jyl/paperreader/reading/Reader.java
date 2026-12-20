package sspu.jyl.paperreader.reading;

import static sspu.jyl.paperreader.infra.Database.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.domain.DocumentView.Anchor;
import sspu.jyl.paperreader.infra.Database;

@RestController
@RequestMapping("/api/read/{id}")
public record Reader(Database db, Documents docs, ObjectMapper json) {
  @GetMapping(produces = "application/json")
  public Object open(
      @RequestAttribute long uid, @PathVariable long id, @RequestParam(required = false) String fmt)
      throws IOException {
    var view = docs.read(uid, id, fmt);
    db.exec("update item set opened=now(6) where id=? and uid=?", id, uid);
    return Map.of(
        "view",
        view,
        "formats",
        docs.assets(uid, id).stream().map(a -> a.get("fmt")).toList(),
        "paper",
        docs.item(uid, id),
        "progress",
        db.rows("select * from progress where item=? and fmt=?", id, view.fmt()),
        "marks",
        db.rows("select * from annotation where item=? order by id", id),
        "notes",
        db.rows("select * from note where item=? order by id desc", id),
        "translations",
        db.rows("select * from translation where item=? order by id", id),
        "chats",
        db.rows(
            "select c.*,r.locator from conversation c join conversation_resource r on"
                + " c.id=r.conversation where r.item=? and r.message is null and c.uid=?",
            id,
            uid));
  }

  // This endpoint does not parse the document or touch the last-opened timestamp.
  @GetMapping("/formats")
  public Object formats(@RequestAttribute long uid, @PathVariable long id) {
    Object paper = docs.item(uid, id).get("paper");
    var sources =
        db.rows(
            "select concat(native_id,version) ref from source where paper=? and platform='ARXIV'",
            paper);
    boolean pending =
        !sources.isEmpty()
            && !db.rows(
                    "select id from import_task where paper=? and status='RUNNING' limit 1", paper)
                .isEmpty();
    return Map.of(
        "ref",
        sources.isEmpty() ? "" : sources.get(0).get("ref"),
        "pending",
        pending,
        "formats",
        docs.assets(uid, id).stream().map(a -> a.get("fmt")).toList());
  }

  @GetMapping(value = "/pdf", produces = "application/pdf")
  public byte[] pdf(
      @RequestAttribute long uid,
      @PathVariable long id,
      @RequestParam(required = false) String hash)
      throws IOException {
    var asset = docs.asset(uid, id, "PDF");
    require(hash == null || hash.equals(asset.get("hash")), "论文已更新，请重新打开");
    return docs.bytes(asset);
  }

  public record Position(String fmt, String hash, int block, double ratio) {}

  @PostMapping("/progress")
  public void progress(@RequestAttribute long uid, @PathVariable long id, @RequestBody Position p)
      throws IOException {
    var view = docs.read(uid, id, p.fmt);
    require(
        p.block >= 0
            && p.block < view.blocks().size()
            && p.ratio >= 0
            && p.ratio <= 1
            && view.hash().equals(p.hash),
        "进度位置无效");
    String loc = json.writeValueAsString(p);
    db.exec(
        "insert into progress values(?,?,?) on duplicate key update locator=?",
        id,
        p.fmt,
        loc,
        loc);
  }

  public record Mark(String kind, Anchor anchor, String body, Long highlight) {}

  @PostMapping("/mark")
  public long mark(@RequestAttribute long uid, @PathVariable long id, @RequestBody Mark m)
      throws IOException {
    require(
        m.anchor != null
            && m.anchor.region() == null
            && ("HIGHLIGHT".equals(m.kind) || "COMMENT".equals(m.kind)),
        "标注参数无效");
    var anchor = docs.read(uid, id, m.anchor.fmt()).canonical(m.anchor);
    if (m.highlight != null) {
      var parent =
          db.one(
              "select locator from annotation where id=? and item=? and kind='HIGHLIGHT'",
              m.highlight,
              id);
      require(
          "COMMENT".equals(m.kind)
              && anchor.equals(json.readValue((String) parent.get("locator"), Anchor.class)),
          "高亮位置不符");
    }
    return db.insert(
        "insert into annotation(item,kind,locator,body,highlight) values(?,?,?,?,?)",
        id,
        m.kind,
        json.writeValueAsString(anchor),
        valid(m.body, 10000),
        m.highlight);
  }

  public record Edit(String body) {}

  @PutMapping("/mark/{key}")
  public void edit(
      @RequestAttribute long uid,
      @PathVariable long id,
      @PathVariable long key,
      @RequestBody Edit edit) {
    docs.item(uid, id);
    require(
        db.exec(
                "update annotation set body=? where item=? and id=?",
                valid(edit.body, 10000),
                id,
                key)
            == 1,
        "标注不存在");
  }

  public record Note(Long note, String title, String body) {}

  @PostMapping("/note")
  public void note(@RequestAttribute long uid, @PathVariable long id, @RequestBody Note n) {
    docs.item(uid, id);
    String title = valid(n.title, 200), body = valid(n.body, 500000);
    if (n.note == null) db.exec("insert into note(item,title,body) values(?,?,?)", id, title, body);
    else
      require(
          db.exec("update note set title=?,body=? where item=? and id=?", title, body, id, n.note)
              > 0,
          "笔记不存在");
  }

  @DeleteMapping("/{type}/{key}")
  public void delete(
      @RequestAttribute long uid,
      @PathVariable long id,
      @PathVariable String type,
      @PathVariable long key) {
    docs.item(uid, id);
    require(Set.of("note", "annotation", "translation").contains(type), "未知记录");
    db.exec("delete from " + type + " where id=? and item=?", key, id);
  }
}

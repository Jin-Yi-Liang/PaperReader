package sspu.jyl.paperreader.service.reading;

import static sspu.jyl.paperreader.domain.Checks.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.util.*;
import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.dao.ReadingDao;
import sspu.jyl.paperreader.domain.DocumentView.Anchor;

@Service
public record ReadingService(ReadingDao dao, DocumentService docs, ObjectMapper json) {
  public Map<String, Object> open(long uid, long id, String fmt) throws IOException {
    var view = docs.read(uid, id, fmt);
    dao.touch(id, uid);
    return Map.of(
        "view",
        view,
        "formats",
        docs.assets(uid, id).stream().map(a -> a.get("fmt")).toList(),
        "paper",
        docs.item(uid, id),
        "progress",
        dao.progress(id, view.fmt()),
        "marks",
        dao.marks(id),
        "notes",
        dao.notes(id),
        "translations",
        dao.translations(id),
        "chats",
        dao.selectionChats(id, uid));
  }

  // This endpoint does not parse the document or touch the last-opened timestamp.
  public Map<String, Object> formats(long uid, long id) {
    Long paper = (Long) docs.item(uid, id).get("paper");
    var sources = dao.sources(paper);
    boolean pending = !sources.isEmpty() && !dao.pendingImports(paper).isEmpty();
    return Map.of(
        "ref",
        sources.isEmpty() ? "" : sources.get(0).get("ref"),
        "pending",
        pending,
        "formats",
        docs.assets(uid, id).stream().map(a -> a.get("fmt")).toList());
  }

  public byte[] pdf(long uid, long id, String hash) throws IOException {
    var asset = docs.asset(uid, id, "PDF");
    require(hash == null || hash.equals(asset.get("hash")), "论文已更新，请重新打开");
    return docs.bytes(asset);
  }

  public record Position(String fmt, String hash, int block, double ratio) {}

  public void progress(long uid, long id, Position p) throws IOException {
    var view = docs.read(uid, id, p.fmt);
    require(
        p.block >= 0
            && p.block < view.blocks().size()
            && p.ratio >= 0
            && p.ratio <= 1
            && view.hash().equals(p.hash),
        "进度位置无效");
    String loc = json.writeValueAsString(p);
    dao.saveProgress(id, p.fmt, loc);
  }

  public record Mark(String kind, Anchor anchor, String body, Long highlight) {}

  public long mark(long uid, long id, Mark m) throws IOException {
    require(
        m.anchor != null
            && m.anchor.region() == null
            && ("HIGHLIGHT".equals(m.kind) || "COMMENT".equals(m.kind)),
        "标注参数无效");
    var anchor = docs.read(uid, id, m.anchor.fmt()).canonical(m.anchor);
    if (m.highlight != null) {
      var parent = dao.highlight(m.highlight, id);
      require(
          "COMMENT".equals(m.kind)
              && anchor.equals(json.readValue((String) parent.get("locator"), Anchor.class)),
          "高亮位置不符");
    }
    return dao.addMark(
        id, m.kind, json.writeValueAsString(anchor), valid(m.body, 10000), m.highlight);
  }

  public record Edit(String body) {}

  public void edit(long uid, long id, long key, Edit edit) {
    docs.item(uid, id);
    require(dao.editMark(valid(edit.body, 10000), id, key) == 1, "标注不存在");
  }

  public record Note(Long note, String title, String body) {}

  public void note(long uid, long id, Note n) {
    docs.item(uid, id);
    String title = valid(n.title, 200), body = valid(n.body, 500000);
    if (n.note == null) dao.addNote(id, title, body);
    else require(dao.editNote(title, body, id, n.note) > 0, "笔记不存在");
  }

  public void delete(long uid, long id, String type, long key) {
    docs.item(uid, id);
    require(Set.of("note", "annotation", "translation").contains(type), "未知记录");
    dao.deleteRecord(key, id, type);
  }
}

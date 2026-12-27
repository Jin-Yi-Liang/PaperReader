package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class ReadingDao {
  private final Sql db;

  public ReadingDao(Sql db) {
    this.db = db;
  }

  public void touch(long item, long uid) {
    db.exec("update item set opened=now(6) where id=? and uid=?", item, uid);
  }

  public List<Map<String, Object>> progress(long item, String format) {
    return db.rows("select * from progress where item=? and fmt=?", item, format);
  }

  public List<Map<String, Object>> marks(long item) {
    return db.rows("select * from annotation where item=? order by id", item);
  }

  public List<Map<String, Object>> notes(long item) {
    return db.rows("select * from note where item=? order by id desc", item);
  }

  public List<Map<String, Object>> translations(long item) {
    return db.rows("select * from translation where item=? order by id", item);
  }

  public List<Map<String, Object>> selectionChats(long item, long uid) {
    return db.rows(
        "select c.id,c.kind,coalesce(c.renamed_title,c.title) title,r.locator"
            + " from conversation c join conversation_resource r on"
            + " c.id=r.conversation where r.item=? and r.message is null and c.uid=?",
        item,
        uid);
  }

  public List<Map<String, Object>> sources(Long paper) {
    return db.rows(
        "select concat(native_id,version) ref from source where paper=? and platform='ARXIV'",
        paper);
  }

  public List<Map<String, Object>> pendingImports(Long paper) {
    return db.rows("select id from import_task where paper=? and status='RUNNING' limit 1", paper);
  }

  public void saveProgress(long item, String format, String locator) {
    db.exec(
        "insert into progress values(?,?,?) on duplicate key update locator=?",
        item,
        format,
        locator,
        locator);
  }

  public Map<String, Object> highlight(long highlight, long item) {
    return db.one(
        "select locator from annotation where id=? and item=? and kind='HIGHLIGHT'",
        highlight,
        item);
  }

  public long addMark(long item, String kind, String locator, String body, Long highlight) {
    return db.insert(
        "insert into annotation(item,kind,locator,body,highlight) values(?,?,?,?,?)",
        item,
        kind,
        locator,
        body,
        highlight);
  }

  public int editMark(String body, long item, long id) {
    return db.exec("update annotation set body=? where item=? and id=?", body, item, id);
  }

  public void addNote(long item, String title, String body) {
    db.exec("insert into note(item,title,body) values(?,?,?)", item, title, body);
  }

  public int editNote(String title, String body, long item, long id) {
    return db.exec("update note set title=?,body=? where item=? and id=?", title, body, item, id);
  }

  public void deleteRecord(long id, long item, String type) {
    String table =
        switch (type) {
          case "annotation", "translation", "note" -> type;
          default -> throw new IllegalArgumentException("Invalid reading record type");
        };
    db.exec("delete from " + table + " where id=? and item=?", id, item);
  }
}

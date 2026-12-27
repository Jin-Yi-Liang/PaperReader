package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class ImportDao {
  private final Sql db;

  public ImportDao(Sql db) {
    this.db = db;
  }

  public long createPrivate(long uid, String title, String key, String hash) {
    return db.insert(
        "insert into personal(uid,title,storage_key,hash) values(?,?,?,?)", uid, title, key, hash);
  }

  public long attachPrivate(long uid, long personal) {
    return db.insert("insert into item(uid,personal) values(?,?)", uid, personal);
  }

  public List<Map<String, Object>> recent(long uid) {
    return db.rows(
        "select id,input,status,paper,source,created from import_task where uid=? order by id desc"
            + " limit 30",
        uid);
  }

  public long start(long uid, String input) {
    return db.insert("insert into import_task(uid,input,status) values(?,?,'RUNNING')", uid, input);
  }

  public void linkSource(long paper, long source, long task) {
    db.exec("update import_task set paper=?,source=? where id=?", paper, source, task);
  }

  public void finish(String status, long task) {
    db.exec("update import_task set status=? where id=? and status='RUNNING'", status, task);
  }

  public void fail(long task) {
    db.exec("update import_task set status='FAILED' where id=?", task);
  }

  public void requireActive(long paper) {
    db.one("select id from paper where id=? and active for share", paper);
  }

  public boolean inTrash(long uid, long paper) {
    return !db.rows("select id from item where uid=? and paper=?"
        + " and deleted_at > now() - interval 30 day and trash_closed_at is null", uid, paper).isEmpty();
  }

  public void attach(long uid, long paper) {
    db.exec("insert into item(uid,paper) values(?,?) on duplicate key update id=id", uid, paper);
  }

  public Map<String, Object> item(long uid, long paper) {
    return db.one("select id from item where uid=? and library_paper=? for share", uid, paper);
  }
}

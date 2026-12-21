package sspu.jyl.paperreader.dao;

import static sspu.jyl.paperreader.domain.Checks.num;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class AdministrationDao {
  private final Sql db;

  public AdministrationDao(Sql db) {
    this.db = db;
  }

  public Map<String, Object> lockRevision(long paper) {
    return db.one("select revision from paper where id=? for update", paper);
  }

  public Map<String, Object> countRunFiles(long paper) {
    return db.one(
        """
select count(*) n from run_file f
join agent_run r on r.id=f.run_id
where exists (select 1 from task_resource t join item i on i.id=t.item where t.task=r.task and i.paper=?)
""",
        paper);
  }

  public List<Map<String, Object>> formats(long paper) {
    return db.rows("select fmt from asset where paper=?", paper);
  }

  public Map<String, Object> lockTitle(long paper) {
    return db.one("select title from paper where id=? for update", paper);
  }

  public List<Map<String, Object>> lockItems(long paper) {
    return db.rows("select id from item where paper=? order by id for update", paper);
  }

  public void queueAssets(long paper) {
    db.exec("insert into cleanup(storage_key) select storage_key from asset where paper=?", paper);
  }

  public void delete(long paper) {
    db.exec("delete from paper where id=?", paper);
  }

  public void setActive(boolean active, long paper) {
    db.exec("update paper set active=?,revision=revision+1 where id=?", active, paper);
  }

  public void updateTitle(String title, long paper) {
    db.exec("update paper set title=?,revision=revision+1 where id=?", title, paper);
  }

  public void clearReviews(long paper) {
    db.exec("delete from review where paper=?", paper);
  }

  public void clearDoiMatches(long paper) {
    db.exec("delete from publication where paper=? and url like 'https://doi.org/%'", paper);
  }

  public void clearReviewMatches(long paper) {
    db.exec("delete from publication where paper=? and url like 'https://openreview.net/%'", paper);
  }

  public List<Map<String, Object>> arxivSources(long paper) {
    return db.rows("select id from source where paper=? and platform='ARXIV'", paper);
  }

  public List<Map<String, Object>> pdfAssets(long paper) {
    return db.rows("select hash,storage_key from asset where paper=? and fmt='PDF'", paper);
  }

  public void queueFile(String key) {
    db.exec("insert into cleanup(storage_key) values(?)", key);
  }

  public void replacePdf(long paper, String key, String digest) {
    db.exec("replace into asset values(?,'PDF',?,?)", paper, key, digest);
  }

  public void advanceRevision(long paper) {
    db.exec("update paper set revision=revision+1 where id=?", paper);
  }

  public void audit(
      long uid,
      String action,
      long target,
      String reason,
      String before,
      String after,
      String oldDigest,
      String newDigest,
      int affected) {
    db.exec(
        "insert into"
            + " audit(uid,action,target,reason,title_before,title_after,hash_before,hash_after,affected_items)"
            + " values(?,?,?,?,?,?,?,?,?)",
        uid,
        action,
        target,
        reason,
        before,
        after,
        oldDigest,
        newDigest,
        affected);
  }

  public List<Map<String, Object>> events() {
    return db.rows("select * from audit order by id desc");
  }

  public List<Map<String, Object>> pendingCleanup() {
    return db.rows("select attempts,count(*) total from cleanup group by attempts");
  }

  private long countFor(String table, long id) {
    return num(
        db.one(
            "select count(*) n from " + table + " r join item i on i.id=r.item where i.paper=?",
            id),
        "n");
  }

  public long enhancements(long paper) {
    return countFor("progress", paper)
        + countFor("annotation", paper)
        + countFor("note", paper)
        + countFor("translation", paper);
  }

  public long references(long paper) {
    return countFor("conversation_resource", paper) + countFor("task_resource", paper);
  }
}

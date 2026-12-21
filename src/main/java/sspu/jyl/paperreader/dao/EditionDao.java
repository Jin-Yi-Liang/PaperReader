package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class EditionDao {
  private final Sql db;

  public EditionDao(Sql db) {
    this.db = db;
  }

  public List<Map<String, Object>> sources(String platform, String nativeId, String version) {
    return db.rows(
        "select id,paper from source where platform=? and native_id=? and version=?",
        platform,
        nativeId,
        version);
  }

  public void requireActive(long paper) {
    db.one("select id from paper where id=? and active", paper);
  }

  public List<String> formats(long paper) {
    return db.sql().queryForList("select fmt from asset where paper=?", String.class, paper);
  }

  public void lockActive(long paper) {
    db.one("select id from paper where id=? and active for update", paper);
  }

  public List<Map<String, Object>> lockAsset(long paper, String format) {
    return db.rows("select paper from asset where paper=? and fmt=? for update", paper, format);
  }

  public void addAsset(long paper, String format, String key, String hash) {
    db.exec("insert into asset values(?,?,?,?)", paper, format, key, hash);
  }

  public long createPaper(String title) {
    return db.insert("insert into paper(title) values(?)", title);
  }

  public long createSource(
      long paper, String platform, String nativeId, String version, String url) {
    return db.insert(
        "insert into source(paper,platform,native_id,version,url) values(?,?,?,?,?)",
        paper,
        platform,
        nativeId,
        version,
        url);
  }

  public void addAuthor(long paper, int seq, String author) {
    db.exec("insert into author values(?,?,?)", paper, seq, author);
  }

  public void addDoi(long paper, String doi) {
    db.exec("insert into identifier values(?,'DOI',?)", paper, doi);
  }

  public void addPublication(long paper, String venue, String url) {
    db.exec("insert into publication(paper,venue,url) values(?,?,?)", paper, venue, url);
  }
}

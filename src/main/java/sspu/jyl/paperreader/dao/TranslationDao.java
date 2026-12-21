package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class TranslationDao {
  private final Sql db;

  public TranslationDao(Sql db) {
    this.db = db;
  }

  public long start(long item, String scope, String locator, String original, String language) {
    return db.insert(
        "insert into translation(item,scope,locator,original,language,status)"
            + " values(?,?,?,?,?,'RUNNING')",
        item,
        scope,
        locator,
        original,
        language);
  }

  public void finish(String result, long id) {
    db.exec("update translation set status='DONE',result=? where id=?", result, id);
  }

  public void fail(long id) {
    db.exec("update translation set status='FAILED' where id=?", id);
  }

  public Map<String, Object> translation(long id, long item) {
    return db.one("select * from translation where id=? and item=?", id, item);
  }
}

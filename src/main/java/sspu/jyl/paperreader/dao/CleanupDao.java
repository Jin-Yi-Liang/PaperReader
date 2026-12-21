package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class CleanupDao {
  private final Sql db;

  public CleanupDao(Sql db) {
    this.db = db;
  }

  public void enqueue(String key) {
    db.exec("insert ignore into cleanup(storage_key) values(?)", key);
  }

  public List<Map<String, Object>> due() {
    return db.rows(
        "select storage_key from cleanup where next_attempt<=now(6) order by next_attempt limit"
            + " 100");
  }

  public void remove(String key) {
    db.exec("delete from cleanup where storage_key=?", key);
  }

  public void postpone(String key) {
    db.exec(
        "update cleanup set attempts=attempts+1,"
            + " next_attempt=timestampadd(second,least(attempts*10,3600),now(6)) where"
            + " storage_key=?",
        key);
  }
}

package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class ModelDao {
  private final Sql db;

  public ModelDao(Sql db) {
    this.db = db;
  }

  public List<Map<String, Object>> publicConfigs(long uid) {
    return db.rows(
        "select id,model,provider,endpoint,is_default from model_config where uid=?", uid);
  }

  public long create(
      long uid, String model, String endpoint, String encryptedKey, boolean primary) {
    return db.insert(
        "insert into model_config(uid,model,endpoint,secret,is_default) values(?,?,?,?,?)",
        uid,
        model,
        endpoint,
        encryptedKey,
        primary);
  }

  public void clearDefault(long uid) {
    db.exec("update model_config set is_default=false where uid=?", uid);
  }

  public int makeDefault(long uid, long id) {
    return db.exec("update model_config set is_default=true where uid=? and id=?", uid, id);
  }

  public void delete(long uid, long id) {
    db.exec("delete from model_config where uid=? and id=?", uid, id);
  }

  public List<Map<String, Object>> defaultConfig(long uid) {
    return db.rows("select id from model_config where uid=? and is_default", uid);
  }

  public Map<String, Object> ownedConfig(long uid, long id) {
    return db.one("select * from model_config where uid=? and id=?", uid, id);
  }
}

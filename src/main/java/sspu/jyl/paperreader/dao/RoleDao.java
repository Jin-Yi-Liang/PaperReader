package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class RoleDao {
  private final Sql db;

  public RoleDao(Sql db) {
    this.db = db;
  }

  public Map<String, Object> lockByUsername(String username) {
    return db.one("select id from account where username=? for update", username);
  }

  public void grantAdmin(long target) {
    db.exec("insert into user_role values(?,'ADMIN')", target);
  }

  public void removeAdmin(long target) {
    db.exec("delete from user_role where uid=? and role_name='ADMIN'", target);
  }

  public void audit(long uid, String action, long target, String reason) {
    db.exec(
        "insert into audit(uid,action,target,reason) values(?,?,?,?)", uid, action, target, reason);
  }
}

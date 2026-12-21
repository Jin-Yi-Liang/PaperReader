package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class AccountDao {
  private final Sql db;

  public AccountDao(Sql db) {
    this.db = db;
  }

  public List<Map<String, Object>> enabledAccount(long uid) {
    return db.rows("select id from account where enabled and id=?", uid);
  }

  public List<Map<String, Object>> permissions(long uid, String permission) {
    return db.rows(
        """
select ur.uid from user_role ur join app_role ar on ar.code=ur.role_name
where ur.uid=? and (ar.all_permissions or exists (
select 1 from role_permission rp where rp.role_name=ur.role_name and rp.permission_code=?))
""",
        uid,
        permission);
  }

  public long create(String username, String digest) {
    return db.insert("insert into account(username,digest) values(?,?)", username, digest);
  }

  public void createPreferences(long uid) {
    db.exec("insert into preference(uid) values(?)", uid);
  }

  public void assignUserRole(long uid) {
    db.exec("insert into user_role values(?,'USER')", uid);
  }

  public List<Map<String, Object>> enabledByName(String username) {
    return db.rows("select * from account where username=? and enabled", username);
  }

  public Map<String, Object> profile(long uid) {
    return db.one(
        "select username,language,font,mode from preference join account on account.id=uid"
            + " where uid=?",
        uid);
  }

  public void updatePreferences(String language, int font, String mode, long uid) {
    db.exec(
        "update preference set language=?,font=?,mode=? where uid=?", language, font, mode, uid);
  }

  public void lock(long uid) {
    db.one("select id from account where id=? and enabled for update", uid);
  }

  public boolean isAdmin(long uid) {
    return !db.rows("select uid from user_role where uid=? and role_name='ADMIN'", uid).isEmpty();
  }

  public String language(long uid) {
    return (String) db.one("select language from preference where uid=?", uid).get("language");
  }
}

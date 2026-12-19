package sspu.jyl.paperreader.identity;

import static sspu.jyl.paperreader.infra.Database.*;

import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.infra.Database;

@RestController
@RequestMapping("/api/admin/roles")
public record Roles(Database db) {
  public record Change(String username, boolean admin, String reason) {}

  @PostMapping
  public void set(@RequestAttribute long uid, @RequestBody Change change) {
    db.atomic(
        () -> {
          db.lock(uid);
          db.checkAdmin(uid);
          long target =
              num(
                  db.one(
                      "select id from account where username=? for update",
                      valid(change.username, 64)),
                  "id");
          require(uid != target, "不能修改自己的管理员权限");
          require(db.admin(target) != change.admin, "该账号已是目标角色");
          if (change.admin) db.exec("insert into user_role values(?,'ADMIN')", target);
          else db.exec("delete from user_role where uid=? and role_name='ADMIN'", target);
          db.exec(
              "insert into audit(uid,action,target,reason) values(?,?,?,?)",
              uid,
              change.admin ? "GRANT_ADMIN" : "REMOVE_ADMIN",
              target,
              valid(change.reason, 500));
          return null;
        });
  }
}

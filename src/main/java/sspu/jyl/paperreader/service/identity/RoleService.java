package sspu.jyl.paperreader.service.identity;

import static sspu.jyl.paperreader.domain.Checks.*;

import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.dao.AccountDao;
import sspu.jyl.paperreader.dao.RoleDao;
import sspu.jyl.paperreader.service.Transactions;

@Service
public record RoleService(
    RoleDao dao, Transactions tx, AccountDao accountDao, AccountService accounts) {
  public record Change(String username, boolean admin, String reason) {}

  public void set(long uid, Change change) {
    tx.atomic(
        () -> {
          accountDao.lock(uid);
          accounts.checkAdmin(uid);
          long target = num(dao.lockByUsername(valid(change.username, 64)), "id");
          require(uid != target, "不能修改自己的管理员权限");
          require(accounts.isAdmin(target) != change.admin, "该账号已是目标角色");
          if (change.admin) dao.grantAdmin(target);
          else dao.removeAdmin(target);
          dao.audit(
              uid,
              change.admin ? "GRANT_ADMIN" : "REMOVE_ADMIN",
              target,
              valid(change.reason, 500));
          return null;
        });
  }
}

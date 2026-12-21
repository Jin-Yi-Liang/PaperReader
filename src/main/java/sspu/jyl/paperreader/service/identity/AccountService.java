package sspu.jyl.paperreader.service.identity;

import static sspu.jyl.paperreader.domain.Checks.*;

import java.util.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.dao.AccountDao;
import sspu.jyl.paperreader.service.Transactions;

@Service
public record AccountService(AccountDao dao, Transactions tx) {
  static final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);

  public record Credentials(String username, String password) {}

  public long authenticate(Credentials c, boolean register) {
    String name = valid(c.username, 64);
    require(
        c.password != null
            && c.password.length() >= 8
            && c.password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 72,
        "密码至少 8 个字符，最多 72 字节");
    long uid;
    if (register) {
      String digest = encoder.encode(c.password);
      uid =
          tx.atomic(
              () -> {
                long id = dao.create(name, digest);
                dao.createPreferences(id);
                dao.assignUserRole(id);
                return id;
              });
    } else {
      var rows = dao.enabledByName(name);
      require(
          !rows.isEmpty() && encoder.matches(c.password, (String) rows.get(0).get("digest")),
          "用户名或密码错误");
      uid = num(rows.get(0), "id");
    }
    return uid;
  }

  public Map<String, Object> me(long uid) {
    return Map.of("profile", dao.profile(uid), "admin", isAdmin(uid));
  }

  public record Settings(String language, int font, String mode) {}

  public void settings(long uid, Settings s) {
    require("APPEND".equals(s.mode) || "REPLACE".equals(s.mode), "译文模式不支持");
    require(s.font >= 12 && s.font <= 36, "字号范围 12–36");
    dao.updatePreferences(valid(s.language, 40), s.font, s.mode, uid);
  }

  public boolean enabled(long uid) {
    return !dao.enabledAccount(uid).isEmpty();
  }

  public boolean permitted(long uid, String permission) {
    return !dao.permissions(uid, permission).isEmpty();
  }

  public boolean isAdmin(long uid) {
    return dao.isAdmin(uid);
  }

  public void checkAdmin(long uid) {
    if (!isAdmin(uid)) throw new sspu.jyl.paperreader.domain.Forbidden("需要管理员权限");
  }
}

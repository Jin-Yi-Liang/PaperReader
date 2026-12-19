package sspu.jyl.paperreader.identity;

import static sspu.jyl.paperreader.infra.Database.*;

import jakarta.servlet.http.*;
import java.util.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.infra.Database;

@RestController
@RequestMapping("/api")
public record Accounts(Database db) {
  static final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);

  public record Credentials(String username, String password) {}

  @PostMapping({"/login", "/register"})
  public void enter(HttpServletRequest r, @RequestBody Credentials c) {
    String name = valid(c.username, 64);
    require(
        c.password != null
            && c.password.length() >= 8
            && c.password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 72,
        "密码至少 8 个字符，最多 72 字节");
    long uid;
    if (r.getRequestURI().equals("/api/register")) {
      String digest = encoder.encode(c.password);
      uid =
          db.atomic(
              () -> {
                long id =
                    db.insert("insert into account(username,digest) values(?,?)", name, digest);
                db.exec("insert into preference(uid) values(?)", id);
                db.exec("insert into user_role values(?,'USER')", id);
                return id;
              });
    } else {
      var rows = db.rows("select * from account where username=? and enabled", name);
      require(
          !rows.isEmpty() && encoder.matches(c.password, (String) rows.get(0).get("digest")),
          "用户名或密码错误");
      uid = num(rows.get(0), "id");
    }
    if (r.getSession(false) != null) r.getSession().invalidate();
    r.getSession().setAttribute("uid", uid);
  }

  @PostMapping("/logout")
  public void logout(HttpSession s) {
    s.invalidate();
  }

  @GetMapping("/me")
  public Object me(@RequestAttribute long uid) {
    return Map.of(
        "profile",
        db.one(
            "select username,language,font,mode from preference join account on account.id=uid"
                + " where uid=?",
            uid),
        "admin",
        db.admin(uid));
  }

  public record Settings(String language, int font, String mode) {}

  @PostMapping("/settings")
  public void settings(@RequestAttribute long uid, @RequestBody Settings s) {
    require("APPEND".equals(s.mode) || "REPLACE".equals(s.mode), "译文模式不支持");
    require(s.font >= 12 && s.font <= 36, "字号范围 12–36");
    db.exec(
        "update preference set language=?,font=?,mode=? where uid=?",
        valid(s.language, 40),
        s.font,
        s.mode,
        uid);
  }
}

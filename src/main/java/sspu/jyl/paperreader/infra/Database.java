package sspu.jyl.paperreader.infra;

import java.util.*;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Component
public record Database(JdbcTemplate sql, TransactionTemplate tx) {
  public List<Map<String, Object>> rows(String q, Object... args) {
    return sql.queryForList(q, args);
  }

  public Map<String, Object> one(String q, Object... args) {
    var r = rows(q, args);
    if (r.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "记录不存在或无权访问");
    return r.get(0);
  }

  public int exec(String q, Object... args) {
    return sql.update(q, args);
  }

  public long insert(String q, Object... args) {
    return atomic(
        () -> {
          exec(q, args);
          return sql.queryForObject("select last_insert_id()", Long.class);
        });
  }

  public <T> T atomic(Supplier<T> fn) {
    return tx.execute(s -> fn.get());
  }

  public static long num(Map<String, Object> r, String k) {
    return ((Number) r.get(k)).longValue();
  }

  public static void require(boolean ok, String msg) {
    if (!ok) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
  }

  public static String valid(String s, int max) {
    require(s != null && !s.isBlank() && s.length() <= max, "内容为空或过长");
    return s.strip();
  }

  public void lock(long u) {
    one("select id from account where id=? and enabled for update", u);
  }

  public boolean admin(long u) {
    return !rows("select uid from user_role where uid=? and role_name='ADMIN'", u).isEmpty();
  }

  public void checkAdmin(long u) {
    if (!admin(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "需要管理员权限");
  }
}

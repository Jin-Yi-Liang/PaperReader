package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import sspu.jyl.paperreader.domain.MissingRecord;

/** JDBC primitives internal to the DAO package. Generated ids must use the same connection. */
@Component
record Sql(JdbcTemplate sql, TransactionTemplate tx) {
  public List<Map<String, Object>> rows(String q, Object... args) {
    return sql.queryForList(q, args);
  }

  public Map<String, Object> one(String q, Object... args) {
    var r = rows(q, args);
    if (r.isEmpty()) throw new MissingRecord();
    return r.get(0);
  }

  public int exec(String q, Object... args) {
    return sql.update(q, args);
  }

  public long insert(String q, Object... args) {
    return tx.execute(
        status -> {
          exec(q, args);
          return sql.queryForObject("select last_insert_id()", Long.class);
        });
  }
}

package sspu.jyl.paperreader.library;

import static sspu.jyl.paperreader.infra.Database.*;

import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import sspu.jyl.paperreader.domain.SourceIdentity;
import sspu.jyl.paperreader.infra.*;

@Component
record EditionStore(Database db, Storage files) {
  record Edition(long paper, long source) {}

  Edition find(SourceIdentity s) {
    var rows =
        db.rows(
            "select id,paper from source where platform=? and native_id=? and version=?",
            s.platform(),
            s.nativeId(),
            s.version());
    return rows.isEmpty() ? null : new Edition(num(rows.get(0), "paper"), num(rows.get(0), "id"));
  }

  Set<String> formats(Edition e) {
    db.one("select id from paper where id=? and active", e.paper());
    return new HashSet<>(
        db.sql().queryForList("select fmt from asset where paper=?", String.class, e.paper()));
  }

  // Only the first asset can create a paper. All later writes are pinned to the original id.
  Edition publish(Edition existing, SourceFetcher.Download metadata, String fmt, byte[] bytes) {
    try {
      return db.atomic(
          () -> {
            Edition target = existing == null ? create(metadata) : existing;
            db.one("select id from paper where id=? and active for update", target.paper());
            if (db.rows(
                    "select paper from asset where paper=? and fmt=? for update",
                    target.paper(),
                    fmt)
                .isEmpty())
              db.exec(
                  "insert into asset values(?,?,?,?)",
                  target.paper(),
                  fmt,
                  files.put("shared/" + target.paper(), bytes),
                  Storage.hash(bytes));
            return target;
          });
    } catch (DuplicateKeyException race) {
      if (existing != null) throw race;
      var winner = find(metadata.source());
      if (winner == null) throw race;
      return publish(winner, metadata, fmt, bytes);
    }
  }

  private Edition create(SourceFetcher.Download d) {
    var s = d.source();
    long pid = db.insert("insert into paper(title) values(?)", d.title());
    long sid =
        db.insert(
            "insert into source(paper,platform,native_id,version,url) values(?,?,?,?,?)",
            pid,
            s.platform(),
            s.nativeId(),
            s.version(),
            s.url());
    int n = 0;
    for (String a : d.authors()) db.exec("insert into author values(?,?,?)", pid, ++n, a);
    if (!d.doi().isBlank()) db.exec("insert into identifier values(?,'DOI',?)", pid, d.doi());
    if (!d.journal().isBlank())
      db.exec("insert into publication(paper,venue,url) values(?,?,?)", pid, d.journal(), s.url());
    return new Edition(pid, sid);
  }
}

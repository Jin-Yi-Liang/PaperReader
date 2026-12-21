package sspu.jyl.paperreader.service.library;

import static sspu.jyl.paperreader.domain.Checks.*;

import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.dao.EditionDao;
import sspu.jyl.paperreader.domain.SourceIdentity;
import sspu.jyl.paperreader.infra.Storage;
import sspu.jyl.paperreader.service.Transactions;
import sspu.jyl.paperreader.service.storage.StorageService;

@Service
record EditionService(EditionDao dao, Transactions tx, StorageService files) {
  record Edition(long paper, long source) {}

  Edition find(SourceIdentity s) {
    var rows = dao.sources(s.platform(), s.nativeId(), s.version());
    return rows.isEmpty() ? null : new Edition(num(rows.get(0), "paper"), num(rows.get(0), "id"));
  }

  Set<String> formats(Edition e) {
    dao.requireActive(e.paper());
    return new HashSet<>(dao.formats(e.paper()));
  }

  // Only the first asset can create a paper. All later writes are pinned to the original id.
  Edition publish(Edition existing, SourceFetcher.Download metadata, String fmt, byte[] bytes) {
    try {
      return tx.atomic(
          () -> {
            Edition target = existing == null ? create(metadata) : existing;
            dao.lockActive(target.paper());
            if (dao.lockAsset(target.paper(), fmt).isEmpty())
              dao.addAsset(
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
    long pid = dao.createPaper(d.title());
    long sid = dao.createSource(pid, s.platform(), s.nativeId(), s.version(), s.url());
    int n = 0;
    for (String a : d.authors()) dao.addAuthor(pid, ++n, a);
    if (!d.doi().isBlank()) dao.addDoi(pid, d.doi());
    if (!d.journal().isBlank()) dao.addPublication(pid, d.journal(), s.url());
    return new Edition(pid, sid);
  }
}

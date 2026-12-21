package sspu.jyl.paperreader.service.library;

import static sspu.jyl.paperreader.domain.Checks.*;

import java.io.IOException;
import java.util.*;
import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.dao.AdministrationDao;
import sspu.jyl.paperreader.infra.Storage;
import sspu.jyl.paperreader.service.Transactions;
import sspu.jyl.paperreader.service.identity.AccountService;
import sspu.jyl.paperreader.service.storage.StorageService;

@Service
public record AdministrationService(
    AdministrationDao dao,
    Transactions tx,
    AccountService accounts,
    LibraryService library,
    StorageService files) {
  public record Impact(
      long id,
      int revision,
      int items,
      int assets,
      long enhancements,
      long references,
      long runFiles) {}

  public record Preview(Impact impact, String token, List<Long> itemIds) {}

  private Preview previewLocked(long id) {
    var paper = dao.lockRevision(id);
    var items = dao.lockItems(id).stream().map(i -> num(i, "id")).toList();
    long enhancements = dao.enhancements(id);
    long references = dao.references(id);
    long runs = num(dao.countRunFiles(id), "n");
    var impact =
        new Impact(
            id,
            (int) paper.get("revision"),
            items.size(),
            dao.formats(id).size(),
            enhancements,
            references,
            runs);
    return new Preview(impact, UUID.randomUUID().toString(), items);
  }

  public Preview preview(long uid, long id) {
    accounts.checkAdmin(uid);
    return tx.atomic(() -> previewLocked(id));
  }

  public void mutate(
      long uid,
      long id,
      String action,
      String reason,
      String token,
      String title,
      byte[] data,
      Preview prior)
      throws IOException {
    accounts.checkAdmin(uid);
    String why = valid(reason, 1000);
    if (data != null) ImportService.pdf(data);
    tx.atomic(
        () -> {
          var paper = dao.lockTitle(id);
          String before = (String) paper.get("title");
          String after = before, oldDigest = null, newDigest = null;
          var items = dao.lockItems(id);
          if (action.equals("DELETE")) {
            Preview actual = previewLocked(id);
            require(
                prior != null
                    && prior.token.equals(token)
                    && prior.impact.equals(actual.impact)
                    && prior.itemIds.equals(actual.itemIds),
                "影响范围可能已变化，请重新预览删除");
          }
          if (Set.of("DELETE", "DISABLE", "REPLACE").contains(action)) {
            for (var item : items) library.invalidate(num(item, "id"), action.equals("DELETE"));
          }
          switch (action) {
            case "DELETE" -> {
              dao.queueAssets(id);
              dao.delete(id);
              after = null;
            }
            case "DISABLE", "ENABLE" -> dao.setActive(action.equals("ENABLE"), id);
            case "EDIT" -> {
              after = valid(title, 2000);
              dao.updateTitle(after, id);
              if (!before.equals(after)) {
                // Title-based matches must not outlive a corrected title.
                dao.clearReviews(id);
                dao.clearDoiMatches(id);
                dao.clearReviewMatches(id);
              }
            }
            case "REPLACE" -> {
              require(data != null, "缺少 PDF");
              // A URL revision contains the digest itself. Replacing it would violate its source
              // identity.
              require(!dao.arxivSources(id).isEmpty(), "普通直链内容变化时请重新导入新版本");
              var previous = dao.pdfAssets(id);
              if (!previous.isEmpty()) {
                oldDigest = (String) previous.get(0).get("hash");
                dao.queueFile((String) previous.get(0).get("storage_key"));
              }
              newDigest = Storage.hash(data);
              dao.replacePdf(id, files.put("shared/" + id, data), newDigest);
              dao.advanceRevision(id);
            }
            default -> require(false, "未知操作");
          }
          dao.audit(uid, action, id, why, before, after, oldDigest, newDigest, items.size());
          return null;
        });
  }

  public Map<String, Object> audit(long uid) {
    accounts.checkAdmin(uid);
    return Map.of("events", dao.events(), "pending", dao.pendingCleanup());
  }
}

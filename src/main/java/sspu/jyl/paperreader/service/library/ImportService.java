package sspu.jyl.paperreader.service.library;

import static sspu.jyl.paperreader.domain.Checks.*;

import java.io.*;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.dao.AccountDao;
import sspu.jyl.paperreader.dao.ImportDao;
import sspu.jyl.paperreader.infra.Storage;
import sspu.jyl.paperreader.service.Transactions;
import sspu.jyl.paperreader.service.storage.StorageService;

@Service
public record ImportService(
    ImportDao dao,
    Transactions tx,
    AccountDao accountDao,
    StorageService files,
    ImportTransfers transfers) {
  public static void pdf(byte[] b) throws IOException {
    require(b.length > 5 && new String(b, 0, 5).equals("%PDF-"), "不是 PDF 文件");
    try (var p = Loader.loadPDF(b)) {
      require(!p.isEncrypted() && p.getNumberOfPages() > 0, "无法读取加密或空白文件");
    }
  }

  public long upload(long uid, String filename, byte[] b) throws IOException {
    pdf(b);
    return tx.atomic(
        () -> {
          long id =
              dao.createPrivate(
                  uid, valid(filename, 500), files.put("private/" + uid, b), Storage.hash(b));
          return dao.attachPrivate(uid, id);
        });
  }

  public List<Map<String, Object>> history(long uid) {
    return dao.recent(uid);
  }

  public record Request(String input) {}

  public long bring(long uid, Request req) throws IOException {
    String input = valid(req.input, 2048);
    long task = dao.start(uid, input);
    try {
      var transfer = transfers.start(input);
      var edition = transfer.first().join();
      long item =
          tx.atomic(
              () -> {
                accountDao.lock(uid);
                long id = attach(uid, edition.paper());
                dao.linkSource(edition.paper(), edition.source(), task);
                return id;
              });
      transfer.finished().thenAccept(status -> dao.finish(status, task));
      return item;
    } catch (Exception e) {
      dao.fail(task);
      if (e instanceof java.util.concurrent.CompletionException) throw new IOException(e);
      throw e;
    }
  }

  public long join(long uid, long paper) {
    return tx.atomic(() -> {
      accountDao.lock(uid);
      return attach(uid, paper);
    });
  }

  long attach(long u, long p) {
    dao.requireActive(p);
    require(!dao.inTrash(u, p), "此论文在最近删除中，可以从那里恢复");
    dao.attach(u, p);
    return num(dao.item(u, p), "id");
  }
}

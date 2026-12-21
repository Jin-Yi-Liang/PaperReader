package sspu.jyl.paperreader.service.library;

import static sspu.jyl.paperreader.domain.Checks.require;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.stereotype.Component;
import sspu.jyl.paperreader.domain.SourceIdentity;
import sspu.jyl.paperreader.service.library.EditionService.Edition;

/** Share the download, never the importing user's session, item or import history. */
@Component
final class ImportTransfers {
  record Transfer(CompletableFuture<Edition> first, CompletableFuture<String> finished) {}

  private final Map<SourceIdentity, Transfer> active = new ConcurrentHashMap<>();
  private final ThreadPoolExecutor workers =
      new ThreadPoolExecutor(
          6,
          6,
          30,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(32),
          new ThreadPoolExecutor.AbortPolicy());
  private final SourceFetcher fetcher;
  private final EditionService store;

  ImportTransfers(SourceFetcher fetcher, EditionService store) {
    this.fetcher = fetcher;
    this.store = store;
    workers.allowCoreThreadTimeOut(true);
  }

  @PreDestroy
  void stop() {
    workers.shutdownNow();
  }

  Transfer start(String input) throws IOException {
    var m = SourceIdentity.arxiv(input);
    if (m.matches() && m.group(2) != null) {
      String id = m.group(1), version = m.group(2).toLowerCase(Locale.ROOT);
      var key = new SourceIdentity("ARXIV", id, version, "https://arxiv.org/abs/" + id + version);
      var edition = store.find(key);
      if (edition != null) return schedule(key, edition, null);
    }
    var metadata = fetcher.download(input);
    return schedule(metadata.source(), store.find(metadata.source()), metadata);
  }

  private Transfer schedule(SourceIdentity key, Edition existing, SourceFetcher.Download metadata) {
    var transfer = new Transfer(new CompletableFuture<>(), new CompletableFuture<>());
    var current = active.putIfAbsent(key, transfer);
    if (current != null) return current;
    try {
      var missing = new LinkedHashSet<>(List.of("HTML", "PDF"));
      if (!key.platform().equals("ARXIV")) missing.remove("HTML");
      if (existing != null) {
        var formats = store.formats(existing);
        require(!formats.isEmpty(), "论文缺少可用的文件");
        missing.removeAll(formats);
        transfer.first.complete(existing);
      }
      var jobs = new ArrayList<CompletableFuture<Void>>();
      for (String fmt : missing) {
        try {
          jobs.add(
              CompletableFuture.runAsync(
                  () -> {
                    try {
                      byte[] data =
                          key.platform().equals("URL")
                              ? metadata.directPdf()
                              : fetcher.fetchFormat(key, fmt);
                      // Serialize just the short commit. Either download can win.
                      synchronized (transfer) {
                        var edition =
                            store.publish(transfer.first.getNow(null), metadata, fmt, data);
                        transfer.first.complete(edition);
                      }
                    } catch (IOException e) {
                      throw new CompletionException(e);
                    }
                  },
                  workers));
        } catch (RejectedExecutionException busy) {
          jobs.add(CompletableFuture.failedFuture(busy));
        }
      }
      CompletableFuture.allOf(jobs.toArray(CompletableFuture[]::new))
          .whenComplete(
              (unused, error) -> {
                active.remove(key, transfer);
                if (!transfer.first.isDone()) {
                  transfer.first.completeExceptionally(new IOException("未取得可读文件", error));
                  transfer.finished.complete("FAILED");
                } else transfer.finished.complete(error == null ? "DONE" : "PARTIAL");
              });
      return transfer;
    } catch (RuntimeException e) {
      active.remove(key, transfer);
      transfer.first.completeExceptionally(e);
      transfer.finished.complete("FAILED");
      throw e;
    }
  }
}

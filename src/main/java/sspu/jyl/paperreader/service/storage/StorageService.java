package sspu.jyl.paperreader.service.storage;

import java.io.IOException;
import java.util.UUID;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.*;
import sspu.jyl.paperreader.dao.CleanupDao;
import sspu.jyl.paperreader.infra.Storage;

@Service
@EnableScheduling
public record StorageService(Storage storage, CleanupDao dao, TransactionTemplate tx) {
  public byte[] get(String key) throws IOException {
    return storage.get(key);
  }

  /** Register compensation before creating bytes, including a partially written file. */
  public String put(String prefix, byte[] bytes) {
    String key = prefix + "/" + UUID.randomUUID();
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          public void afterCompletion(int status) {
            if (status != STATUS_ROLLED_BACK) return;
            try {
              storage.delete(key);
            } catch (IOException | IllegalArgumentException e) {
              // The enclosing transaction is already rolled back; persist a retry independently.
              var retry = new TransactionTemplate(tx.getTransactionManager());
              retry.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
              retry.executeWithoutResult(s -> dao.enqueue(key));
            }
          }
        });
    storage.write(key, bytes);
    return key;
  }

  @Scheduled(fixedDelay = 3000)
  public void clean() {
    for (var r : dao.due()) {
      String k = (String) r.get("storage_key");
      try {
        storage.delete(k);
        dao.remove(k);
      } catch (IOException | IllegalArgumentException e) {
        dao.postpone(k);
      }
    }
  }
}

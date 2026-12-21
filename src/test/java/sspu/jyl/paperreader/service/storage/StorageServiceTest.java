package sspu.jyl.paperreader.service.storage;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.transaction.support.TransactionSynchronization.*;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.*;
import sspu.jyl.paperreader.dao.CleanupDao;
import sspu.jyl.paperreader.infra.Storage;

class StorageServiceTest {
  @TempDir Path root;
  private final CleanupDao queue = mock(CleanupDao.class);

  @ParameterizedTest
  @ValueSource(ints = {STATUS_ROLLED_BACK, STATUS_COMMITTED})
  void filesFollowTransactionOutcome(int outcome) throws Exception {
    var service =
        new StorageService(new Storage(root.toString()), queue, new TransactionTemplate());
    TransactionSynchronizationManager.initSynchronization();
    try {
      byte[] pdf = {1, 2, 3};
      String key = service.put("private/10", pdf);
      assertArrayEquals(pdf, service.get(key));
      TransactionSynchronizationUtils.triggerAfterCompletion(outcome);
      assertEquals(outcome == STATUS_COMMITTED, Files.exists(root.resolve(key)));
      verifyNoInteractions(queue);
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  @Test
  void failedCleanupIsRetriedAndNeverEscapesStorage() throws Exception {
    var service =
        new StorageService(new Storage(root.toString()), queue, new TransactionTemplate());
    String key = "private/10";
    Path folder = Files.createDirectories(root.resolve(key));
    Path occupied = Files.createFile(folder.resolve("pending"));
    when(queue.due())
        .thenReturn(List.of(Map.of("storage_key", key), Map.of("storage_key", "../elsewhere")));
    service.clean();
    verify(queue).postpone(key);
    verify(queue).postpone("../elsewhere");
    verify(queue, never()).remove(anyString());
    Files.delete(occupied);
    service.clean();
    verify(queue).remove(key);
    assertFalse(Files.exists(folder));
  }
}

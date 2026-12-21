package sspu.jyl.paperreader.service.library;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sspu.jyl.paperreader.domain.SourceIdentity;
import sspu.jyl.paperreader.service.library.EditionService.Edition;

class ImportTransfersTest {
  private final SourceFetcher fetcher = mock(SourceFetcher.class);
  private final EditionService store = mock(EditionService.class);
  private final ImportTransfers transfers = new ImportTransfers(fetcher, store);
  private final String id = "2402.08954v1";
  private final SourceIdentity source =
      new SourceIdentity("ARXIV", "2402.08954", "v1", "https://arxiv.org/abs/" + id);
  private final SourceFetcher.Download metadata =
      new SourceFetcher.Download(source, "Sample", List.of(), "", "", null);
  private final Edition edition = new Edition(17, 19);
  private final byte[] payload = {1, 2, 3};

  @BeforeEach
  void setup() throws Exception {
    when(fetcher.download(id)).thenReturn(metadata);
    when(store.publish(any(), any(), anyString(), same(payload))).thenReturn(edition);
  }

  @AfterEach
  void close() {
    transfers.stop();
  }

  @ParameterizedTest
  @ValueSource(strings = {"HTML", "PDF"})
  void eitherFormatCanOpenWhileTheOtherIsInFlight(String first) throws Exception {
    String late = first.equals("HTML") ? "PDF" : "HTML";
    var downloading = new CountDownLatch(2);
    var release = new CountDownLatch(1);
    when(fetcher.fetchFormat(eq(source), anyString()))
        .thenAnswer(
            invocation -> {
              downloading.countDown();
              if (!downloading.await(3, TimeUnit.SECONDS))
                throw new IOException("sequential download");
              if (late.equals(invocation.getArgument(1)) && !release.await(5, TimeUnit.SECONDS))
                throw new IOException("blocked");
              return payload;
            });
    var job = transfers.start(id);
    try {
      assertEquals(edition, job.first().get(4, TimeUnit.SECONDS));
      assertFalse(job.finished().isDone());
      verify(store).publish(null, metadata, first, payload);
      when(store.find(source)).thenReturn(edition);
      assertSame(job, transfers.start(source.url()));
    } finally {
      release.countDown();
    }
    assertEquals("DONE", job.finished().get(3, TimeUnit.SECONDS));
    verify(store).publish(edition, metadata, late, payload);
    verify(fetcher, times(2)).fetchFormat(eq(source), anyString());
  }

  @Test
  void failureLeavesFirstAssetAndRetryFetchesOnlyMissingFormat() throws Exception {
    when(fetcher.fetchFormat(source, "PDF")).thenThrow(new IOException()).thenReturn(payload);
    when(fetcher.fetchFormat(source, "HTML")).thenReturn(payload);
    var job = transfers.start(id);
    assertEquals(edition, job.first().get(3, TimeUnit.SECONDS));
    assertEquals("PARTIAL", job.finished().get(3, TimeUnit.SECONDS));
    when(store.find(source)).thenReturn(edition);
    when(store.formats(edition)).thenReturn(Set.of("HTML"));
    var retry = transfers.start(id);
    assertEquals(edition, retry.first().getNow(null));
    assertEquals("DONE", retry.finished().get(3, TimeUnit.SECONDS));
    verify(fetcher).fetchFormat(source, "HTML");
    verify(fetcher, times(2)).fetchFormat(source, "PDF");
    verify(store).publish(edition, null, "PDF", payload);
  }

  @Test
  void noReadableFormatDoesNotPublishAnEmptyPaper() throws Exception {
    when(fetcher.fetchFormat(eq(source), anyString())).thenThrow(new IOException());
    var job = transfers.start(id);
    assertEquals("FAILED", job.finished().get(3, TimeUnit.SECONDS));
    assertTrue(job.first().isCompletedExceptionally());
    verify(store, never()).publish(any(), any(), any(), any());
  }
}

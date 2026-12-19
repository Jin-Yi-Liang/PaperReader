package sspu.jyl.paperreader.library;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.Map;
import org.apache.pdfbox.pdmodel.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;
import sspu.jyl.paperreader.domain.FolderTree;
import sspu.jyl.paperreader.infra.Remote;

class LibraryTest {
  @Test
  void movingIntoDescendantIsInvalid() {
    var parents = Map.of(2L, 1L, 3L, 2L);
    assertFalse(FolderTree.mayMove(1L, 3L, parents::get));
    assertTrue(FolderTree.mayMove(3L, 1L, parents::get));
  }

  static class Fixture extends Remote {
    byte[] current;

    @Override
    public byte[] fetch(String url) {
      return current;
    }

    void pages(int count) throws IOException {
      try (var pdf = new PDDocument()) {
        for (int i = 0; i < count; i++) pdf.addPage(new PDPage());
        var bytes = new ByteArrayOutputStream();
        pdf.save(bytes);
        current = bytes.toByteArray();
      }
    }
  }

  @Test
  void urlRevisionsAreScopedToSource() throws IOException {
    var remote = new Fixture();
    var fetcher =
        new SourceFetcher(remote, new MockEnvironment().withProperty("PDF_HOSTS", "example.com"));
    remote.pages(1);
    var a = fetcher.download("https://example.com/a.pdf").source();
    var b = fetcher.download("https://example.com/b.pdf").source();
    assertNotEquals(a.nativeId(), b.nativeId());
    assertEquals(a.version(), b.version());
    remote.pages(2);
    var next = fetcher.download("https://example.com/a.pdf").source();
    assertEquals(a.nativeId(), next.nativeId());
    assertNotEquals(a.version(), next.version());
    assertThrows(
        ResponseStatusException.class, () -> fetcher.download("https://not-allowed.example/a.pdf"));
  }
}

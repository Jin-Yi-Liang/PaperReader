package sspu.jyl.paperreader.infra;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Component;

@Component
public class Remote {
  public byte[] fetch(String url) throws IOException {
    var c = (HttpURLConnection) URI.create(url).toURL().openConnection();
    c.setInstanceFollowRedirects(false);
    c.setConnectTimeout(8000);
    c.setReadTimeout(20000);
    c.setRequestProperty("User-Agent", "PaperReader/1.0");
    try {
      if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
      try (var in = c.getInputStream()) {
        byte[] b = in.readNBytes(33554433);
        if (b.length > 33554432) throw new IOException("size");
        return b;
      }
    } finally {
      c.disconnect();
    }
  }

  public String text(String url) throws IOException {
    return new String(fetch(url), StandardCharsets.UTF_8);
  }
}

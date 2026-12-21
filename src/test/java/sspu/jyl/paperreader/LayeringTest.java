package sspu.jyl.paperreader;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Keep accidental imports and embedded queries out of the web and use-case layers. */
class LayeringTest {
  private static final Path ROOT = Path.of("src/main/java/sspu/jyl/paperreader");
  private static final Pattern SQL =
      Pattern.compile(
          "(?i)\"+\\s*(?:select\\s+.+?\\s+from\\s|insert\\s+(?:ignore\\s+)?into\\b|replace\\s+into\\b|delete\\s+from\\b|update\\s+\\w+\\s+set\\s)");

  @Test
  void checkLayerBoundaries() throws Exception {
    try (var files = Files.walk(ROOT)) {
      for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
        String source = Files.readString(file);
        String layer = ROOT.relativize(file).getName(0).toString();
        if (!layer.equals("dao")) {
          reject(file, source, "org.springframework.jdbc.", "java.sql.", "javax.sql.");
          assertFalse(SQL.matcher(source).find(), "SQL outside a DAO: " + file);
        }
        if (!layer.equals("controller"))
          reject(
              file,
              source,
              "jakarta.servlet.",
              "org.springframework.web.",
              "paperreader.controller.");
        switch (layer) {
          case "controller" ->
              reject(
                  file,
                  source,
                  "paperreader.dao.",
                  "paperreader.infra.",
                  "org.springframework.transaction.");
          case "dao" -> reject(file, source, "paperreader.service.", "paperreader.infra.");
          case "domain" ->
              reject(
                  file,
                  source,
                  "org.springframework.",
                  "paperreader.service.",
                  "paperreader.infra.",
                  "paperreader.dao.");
          case "infra" -> reject(file, source, "paperreader.dao.");
        }
      }
    }
  }

  private static void reject(Path path, String source, String... forbidden) {
    for (String token : forbidden)
      assertFalse(source.contains(token), path + " depends on " + token);
  }
}

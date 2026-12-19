package sspu.jyl.paperreader.domain;

import java.util.regex.*;

public record SourceIdentity(String platform, String nativeId, String version, String url) {
  static final Pattern ARXIV =
      Pattern.compile(
          "(?i)(?:arxiv:|https?://(?:www\\.)?arxiv\\.org/(?:abs|pdf|html)/)?(\\d{4}\\.\\d{4,5}|[a-z-]+(?:\\.[a-z]{2})?/\\d{7})(v[1-9]\\d*)?(?:\\.pdf)?(?:[?#].*)?");

  public static Matcher arxiv(String input) {
    return ARXIV.matcher(input);
  }

  public SourceIdentity {
    if (version.isBlank()) throw new IllegalArgumentException();
  }
}

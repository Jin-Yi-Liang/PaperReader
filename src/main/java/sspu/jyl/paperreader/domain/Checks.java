package sspu.jyl.paperreader.domain;

import java.util.Map;

public final class Checks {
  private Checks() {}

  public static long num(Map<String, Object> r, String k) {
    return ((Number) r.get(k)).longValue();
  }

  public static void require(boolean ok, String msg) {
    if (!ok) throw new InvalidInput(msg);
  }

  public static String valid(String s, int max) {
    require(s != null && !s.isBlank() && s.length() <= max, "内容为空或过长");
    return s.strip();
  }
}

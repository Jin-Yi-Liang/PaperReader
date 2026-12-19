package sspu.jyl.paperreader.domain;

public record Grant(long item, String fmt, String hash, boolean revoked) {
  public boolean allows(long requested, String actual) {
    return !revoked && item == requested && hash.equals(actual);
  }
}

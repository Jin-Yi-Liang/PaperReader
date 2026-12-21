package sspu.jyl.paperreader.domain;

public class Forbidden extends RuntimeException {
  public Forbidden(String message) {
    super(message);
  }
}

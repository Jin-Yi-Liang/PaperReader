package sspu.jyl.paperreader.domain;

public class InvalidInput extends RuntimeException {
  public InvalidInput(String message) {
    super(message);
  }
}

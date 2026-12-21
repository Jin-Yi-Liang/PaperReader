package sspu.jyl.paperreader.domain;

public record ModelChoice(long id, String model, String endpoint, String key) {
  public String toString() {
    return model;
  }
}

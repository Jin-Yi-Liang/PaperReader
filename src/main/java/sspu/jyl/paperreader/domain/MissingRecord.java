package sspu.jyl.paperreader.domain;

public class MissingRecord extends RuntimeException {
  public MissingRecord() {
    super("记录不存在或无权访问");
  }
}

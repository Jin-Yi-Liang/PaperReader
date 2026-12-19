package sspu.jyl.paperreader.domain;


/**
 * One task can be attempted again after cancellation or failure. Each attempt gets its own files.
 */
public enum RunState {
  NEW,
  RUNNING,
  DONE,
  FAILED,
  CANCELLED;

  public boolean mayStart() {
    return this == NEW || this == FAILED || this == CANCELLED;
  }

  public boolean terminal() {
    return this == DONE || this == FAILED || this == CANCELLED;
  }
}

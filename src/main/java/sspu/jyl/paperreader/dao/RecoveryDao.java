package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class RecoveryDao {
  private final Sql db;

  public RecoveryDao(Sql db) {
    this.db = db;
  }

  public void interruptTranslations() {
    db.exec("update translation set status='FAILED' where status='RUNNING'");
  }

  public void interruptImports() {
    db.exec(
        "update import_task set status=if(paper is null,'FAILED','PARTIAL') where"
            + " status='RUNNING'");
  }

  public void interruptRuns() {
    db.exec(
        "update agent_run set status='FAILED',error_code='INTERRUPTED',finished=now(6) where"
            + " status='RUNNING'");
  }

  public void interruptTasks() {
    db.exec(
        "update agent_task set status='FAILED',error_code='INTERRUPTED' where status in"
            + " ('RUNNING','NEW')");
  }
}

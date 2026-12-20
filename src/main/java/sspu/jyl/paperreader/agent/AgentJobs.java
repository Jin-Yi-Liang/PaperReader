package sspu.jyl.paperreader.agent;

import java.util.concurrent.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.*;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;
import sspu.jyl.paperreader.infra.Database;

/**
 * Single-server worker registry. MySQL, rather than this process-local index, decides the outcome.
 */
@Component
final class AgentJobs implements ApplicationRunner {
  private final Database db;
  private final TaskExecutor pool;
  private final ConcurrentMap<Long, FutureTask<Void>> pending = new ConcurrentHashMap<>();

  AgentJobs(Database db, @Qualifier("applicationTaskExecutor") TaskExecutor pool) {
    this.db = db;
    this.pool = pool;
  }

  @Override
  public void run(ApplicationArguments args) {
    // After a process restart no old in-memory worker can finish. No implicit replay or extra model
    // charge.
    db.atomic(
        () -> {
          db.exec("update translation set status='FAILED' where status='RUNNING'");
          db.exec(
              "update import_task set status=if(paper is null,'FAILED','PARTIAL') where"
                  + " status='RUNNING'");
          db.exec(
              "update agent_run set status='FAILED',error_code='INTERRUPTED',finished=now(6) where"
                  + " status='RUNNING'");
          db.exec(
              "update agent_task set status='FAILED',error_code='INTERRUPTED' where status in"
                  + " ('RUNNING','NEW')");
          return null;
        });
  }

  void submit(long run, Runnable work) {
    FutureTask<Void> job =
        new FutureTask<>(work, null) {
          @Override
          protected void done() {
            pending.remove(run, this);
          }
        };
    pending.put(run, job);
    try {
      pool.execute(job);
    } catch (RejectedExecutionException e) {
      job.cancel(false);
      throw e;
    }
  }

  void cancel(long run) {
    var job = pending.get(run);
    if (job != null) job.cancel(true);
  }
}

package sspu.jyl.paperreader.service.agent;

import java.util.concurrent.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.*;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.dao.RecoveryDao;
import sspu.jyl.paperreader.service.Transactions;

/**
 * Single-server worker registry. MySQL, rather than this process-local index, decides the outcome.
 */
@Service
final class AgentJobs implements ApplicationRunner {
  private final RecoveryDao dao;
  private final Transactions tx;
  private final TaskExecutor pool;
  private final ConcurrentMap<Long, FutureTask<Void>> pending = new ConcurrentHashMap<>();

  AgentJobs(
      RecoveryDao dao, Transactions tx, @Qualifier("applicationTaskExecutor") TaskExecutor pool) {
    this.dao = dao;
    this.tx = tx;
    this.pool = pool;
  }

  @Override
  public void run(ApplicationArguments args) {
    // After a process restart no old in-memory worker can finish. No implicit replay or extra model
    // charge.
    tx.atomic(
        () -> {
          dao.interruptTranslations();
          dao.interruptImports();
          dao.interruptRuns();
          dao.interruptTasks();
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

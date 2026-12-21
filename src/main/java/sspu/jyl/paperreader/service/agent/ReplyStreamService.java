package sspu.jyl.paperreader.service.agent;

import static sspu.jyl.paperreader.domain.Checks.*;

import jakarta.annotation.PreDestroy;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.dao.ConversationDao;

/** Ephemeral, per-attempt previews. Only ExecutionService commits an answer to the conversation. */
@Service
public final class ReplyStreamService {
  private final ConversationDao dao;
  private final AccessService access;
  private final ConcurrentMap<Long, Live> active = new ConcurrentHashMap<>();
  private final ScheduledExecutorService events = Executors.newScheduledThreadPool(3);

  public ReplyStreamService(ConversationDao dao, AccessService access) {
    this.dao = dao;
    this.access = access;
  }

  @PreDestroy
  void close() {
    events.shutdownNow();
  }

  Live begin(ExecutionService.Attempt a) {
    var live = new Live(a);
    active.put(a.run(), live);
    return live;
  }

  void end(ExecutionService.Attempt a) {
    active.remove(a.run());
  }

  public record Update(
      String stage,
      int sources,
      int turns,
      int thinking,
      String summary,
      long elapsed,
      String delta) {}

  static final class Live implements AgentRuntime.Output {
    final ExecutionService.Attempt attempt;
    private final long start = System.nanoTime();
    private final StringBuilder answer = new StringBuilder();
    private final StringBuilder summary = new StringBuilder();
    private String stage = "正在核对授权";
    private int sources, turns, thinking;
    private Long previous;

    Live(ExecutionService.Attempt attempt) {
      this.attempt = attempt;
    }

    synchronized void stage(String label) {
      stage = label;
    }

    synchronized void context(int sources, int turns, Long previous) {
      this.sources = sources;
      this.turns = turns;
      this.previous = previous;
      stage = "正在整理上下文";
    }

    public synchronized void thinking(int count, String publicSummary) {
      thinking += count;
      int remaining = 4000 - summary.length();
      if (remaining > 0)
        summary.append(publicSummary, 0, Math.min(remaining, publicSummary.length()));
      if (answer.isEmpty()) stage = "正在思考";
    }

    public synchronized void append(String text) {
      stage = "正在生成回答";
      answer.append(text);
    }

    synchronized Update snapshot(int offset) {
      return new Update(
          stage,
          sources,
          turns,
          thinking,
          summary.toString(),
          TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start),
          answer.substring(offset));
    }

    synchronized Long previous() {
      return previous;
    }
  }

  public interface Listener {
    boolean active();

    void progress(Update update) throws java.io.IOException;

    void settled() throws java.io.IOException;

    void close();
  }

  public void watch(long uid, long chat, long message, Listener listener) {
    var row = dao.runForMessage(uid, chat, message);
    var live = row.get("run_id") == null ? null : active.get(num(row, "run_id"));
    // Coalesce tokens per subscriber. A new connection replays from the beginning of this run.
    events.execute(
        new Runnable() {
          int offset;
          long lastSecond = -1;

          public void run() {
            try {
              if (!listener.active()) {
                listener.close();
                return;
              }
              if (live == null || active.get(live.attempt.run()) != live) {
                listener.settled();
                listener.close();
                return;
              }
              var update = live.snapshot(offset);
              if (update.elapsed() != lastSecond || !update.delta().isEmpty()) {
                var a = live.attempt;
                access.current(uid, a.task(), a.run(), null, false);
                Long previous = live.previous();
                if (previous != null)
                  require(previous.equals(access.history(chat, a.task(), false).task()), "历史授权已失效");
                listener.progress(update);
                lastSecond = update.elapsed();
                offset += update.delta().length();
              }
              events.schedule(this, 250, TimeUnit.MILLISECONDS);
            } catch (Exception e) {
              listener.close();
            }
          }
        });
  }
}

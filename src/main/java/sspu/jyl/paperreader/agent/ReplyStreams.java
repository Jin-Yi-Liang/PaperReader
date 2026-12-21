package sspu.jyl.paperreader.agent;

import static sspu.jyl.paperreader.infra.Database.*;

import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpSession;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import sspu.jyl.paperreader.infra.Database;

/** Ephemeral, per-attempt previews. Only Execution commits an answer to the conversation. */
@RestController
@RequestMapping("/api/chats")
public final class ReplyStreams {
  private final Database db;
  private final Access access;
  private final ConcurrentMap<Long, Live> active = new ConcurrentHashMap<>();
  private final ScheduledExecutorService events = Executors.newScheduledThreadPool(3);

  public ReplyStreams(Database db, Access access) {
    this.db = db;
    this.access = access;
  }

  @PreDestroy
  void close() {
    events.shutdownNow();
  }

  Live begin(Execution.Attempt a) {
    var live = new Live(a);
    active.put(a.run(), live);
    return live;
  }

  void end(Execution.Attempt a) {
    active.remove(a.run());
  }

  record Update(
      String stage,
      int sources,
      int turns,
      int thinking,
      String summary,
      long elapsed,
      String delta) {}

  static final class Live implements AgentRuntime.Output {
    final Execution.Attempt attempt;
    private final long start = System.nanoTime();
    private final StringBuilder answer = new StringBuilder();
    private final StringBuilder summary = new StringBuilder();
    private String stage = "正在核对授权";
    private int sources, turns, thinking;
    private Long previous;

    Live(Execution.Attempt attempt) {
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

  @GetMapping(
      value = "/{chat}/messages/{message}/stream",
      produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter watch(
      @RequestAttribute long uid,
      @PathVariable long chat,
      @PathVariable long message,
      HttpSession session) {
    var row =
        db.one(
            """
            select t.id, r.id run_id from conversation c
              join agent_task t on t.conversation=c.id
              left join agent_run r on r.task=t.id and r.status='RUNNING'
            where c.uid=? and c.id=? and t.message=?
            """,
            uid,
            chat,
            message);
    var emitter = new SseEmitter(300000L);
    var closed = new AtomicBoolean();
    emitter.onCompletion(() -> closed.set(true));
    emitter.onTimeout(() -> closed.set(true));
    emitter.onError(e -> closed.set(true));
    var live = row.get("run_id") == null ? null : active.get(num(row, "run_id"));
    // Coalesce tokens per subscriber. A new connection replays from the beginning of this run.
    events.execute(
        new Runnable() {
          int offset;
          long lastSecond = -1;

          public void run() {
            if (closed.get()) return;
            try {
              if (live == null || active.get(live.attempt.run()) != live) {
                emitter.send(SseEmitter.event().name("settled").data("reload"));
                emitter.complete();
                return;
              }
              var update = live.snapshot(offset);
              if (update.elapsed() != lastSecond || !update.delta().isEmpty()) {
                require(Objects.equals(session.getAttribute("uid"), uid), "会话失效");
                var a = live.attempt;
                access.current(uid, a.task(), a.run(), null, false);
                Long previous = live.previous();
                if (previous != null)
                  require(previous.equals(access.history(chat, a.task(), false).task()), "历史授权已失效");
                emitter.send(SseEmitter.event().name("progress").data(update));
                lastSecond = update.elapsed();
                offset += update.delta().length();
              }
              events.schedule(this, 250, TimeUnit.MILLISECONDS);
            } catch (Exception e) {
              emitter.complete();
            }
          }
        });
    return emitter;
  }
}

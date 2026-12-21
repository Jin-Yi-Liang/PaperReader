package sspu.jyl.paperreader.service.agent;

import static sspu.jyl.paperreader.domain.Checks.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.dao.AccountDao;
import sspu.jyl.paperreader.dao.ExecutionDao;
import sspu.jyl.paperreader.domain.*;
import sspu.jyl.paperreader.domain.ModelChoice;
import sspu.jyl.paperreader.service.Transactions;
import sspu.jyl.paperreader.service.reading.DocumentService;
import sspu.jyl.paperreader.service.storage.StorageService;

@Service
public record ExecutionService(
    ExecutionDao dao,
    Transactions tx,
    AccountDao accountDao,
    StorageService files,
    DocumentService docs,
    ModelService models,
    AgentRuntime runtime,
    ObjectMapper json,
    Materials materials,
    AccessService access,
    AgentJobs jobs,
    ReplyStreamService streams,
    sspu.jyl.paperreader.service.reading.VisualService visuals) {
  record Attempt(long uid, long conversation, long task, long run) {}

  long message(long c, String role, String body) {
    dao.lockConversation(c);
    long seq = num(dao.lastSequence(c), "n") + 1;
    return dao.appendMessage(c, seq, role, body);
  }

  Attempt prepare(long u, long t) {
    var task = access.task(u, t, true);
    long c = num(task, "conversation");
    require(RunState.valueOf((String) task.get("status")).mayStart(), "当前任务无法重试");
    require(dao.runningTasks(c).isEmpty(), "当前对话仍有任务在运行");
    access.eligible(u, t);
    var choice = choice(u, task);
    long n = num(dao.countAttempts(t), "n") + 1;
    dao.startTask(t);
    long r = dao.startAttempt(t, n, choice.model(), choice.id(), choice.endpoint());
    return new Attempt(u, c, t, r);
  }

  void start(Attempt a) {
    try {
      jobs.submit(a.run, () -> execute(a));
    } catch (RuntimeException e) {
      fail(a, "EXECUTION_FAILED");
    }
  }

  ModelChoice choice(long u, Map<String, Object> task) {
    var choice = models.choose(u, num(task, "model_id"));
    require(
        choice.model().equals(task.get("model_name"))
            && choice.endpoint().equals(task.get("endpoint")),
        "模型已变化");
    return choice;
  }

  void save(Attempt a, String kind, byte[] content) {
    dao.indexFile(a.run, kind, files.put("tasks/" + a.task + "/" + a.run + "/" + kind, content));
  }

  byte[] encode(Object data) {
    try {
      return json.writeValueAsBytes(data);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  void fail(Attempt a, String code) {
    try {
      recordFailure(a, code, !code.equals("STORAGE_FAILURE"));
    } catch (UncheckedIOException | org.springframework.dao.DataAccessException e) {
      // Roll back the file/index pair, then preserve the terminal status even if storage is down.
      recordFailure(a, code, false);
    }
  }

  private void recordFailure(Attempt a, String code, boolean archive) {
    tx.atomic(
        () -> {
          var task = access.task(a.uid, a.task, true);
          if (dao.failAttempt(code, a.run) == 0) return null;
          // Never recreate a run file after a concurrent purge of the associated item.
          if (archive
              && !Boolean.TRUE.equals(task.get("revoked"))
              && dao.revokedItems(a.task).isEmpty())
            save(a, "error.json", encode(Map.of("error", code)));
          dao.failTask(code, a.task);
          return null;
        });
  }

  void validate(Attempt a, AccessService.Previous history, boolean locking) {
    access.current(a.uid, a.task, a.run, null, locking);
    if (history.task() != null)
      require(
          Objects.equals(history.task(), access.history(a.conversation, a.task, locking).task()),
          "历史授权已变化");
  }

  void execute(Attempt a) {
    long u = a.uid, c = a.conversation, t = a.task, r = a.run;
    String error = "RESOURCE_UNAVAILABLE";
    var live = streams.begin(a);
    try {
      var task = access.task(u, t, false);
      String goal = (String) task.get("goal");
      String q = (String) task.get("body");
      var grants = access.current(u, t, r, null, false);
      live.stage("已核对本轮授权");
      var sources = new ArrayList<Object>();
      var trace = new ArrayList<Object>();
      var images = new ArrayList<String>();
      boolean selection = "SELECTION".equals(task.get("kind"));
      for (var g : grants) {
        long id = g.item();
        access.current(u, t, r, id, false);
        live.stage("正在阅读文献 " + (sources.size() + 1) + " / " + grants.size());
        var doc = docs.read(u, id, g.fmt());
        require(g.allows(id, doc.hash()), "版本变化");
        String content;
        if (selection) {
          var ref = dao.selection(c, id);
          var anchor = json.readValue((String) ref.get("locator"), DocumentView.Anchor.class);
          if (anchor.region() != null) {
            var region = anchor.region();
            doc.resolve(anchor, true);
            require(models.vision().contains(task.get("model_name")), "模型未启用视觉");
            for (int n = 0; n < region.pages(); n++) {
              access.current(u, t, r, id, false);
              byte[] png = visuals.render(u, id, doc, anchor.block() + n, region.index(), region);
              images.add(Base64.getEncoder().encodeToString(png));
              trace.add(Map.of("visual", region, "block", anchor.block() + n));
            }
          }
          content =
              goal.equals("EXPLAIN") || anchor.region() != null
                  ? doc.explanationContext(anchor)
                  : doc.resolve(anchor, true);
        } else content = Materials.excerpt(doc, Math.max(300, 90000 / grants.size()), q);
        sources.add(Map.of("item", id, "title", docs.item(u, id).get("title"), "text", content));
        trace.add(Map.of("read", id, "format", doc.fmt(), "hash", doc.hash()));
      }
      List<Materials.Discovery> discoveries = new ArrayList<>();
      if (goal.equals("DISCOVER")) {
        access.current(u, t, r, null, false);
        error = "SEARCH_UNAVAILABLE";
        live.stage("正在检索 arXiv");
        discoveries.addAll(materials.discover(q));
        if (discoveries.isEmpty()) {
          fail(a, "NO_RESULTS");
          return;
        }
        sources.addAll(discoveries);
        trace.add(Map.of("search", "arXiv", "query", q));
      }
      String system = Materials.instructions(goal, accountDao.language(u), !images.isEmpty());
      var history = access.history(c, t, false);
      String context =
          json.writeValueAsString(
              Map.of("question", q, "sources", sources, "dialogue", history.messages()));
      live.context(sources.size(), history.messages().size() / 2, history.task());
      var choice = choice(u, task);
      error = "STORAGE_FAILURE";
      tx.atomic(
          () -> {
            validate(a, history, true);
            dao.recordPrevious(history.task(), t);
            save(
                a,
                "manifest.json",
                encode(
                    Map.of(
                        "task",
                        t,
                        "run",
                        r,
                        "provider",
                        "CHAT_COMPLETIONS",
                        "model",
                        choice.model(),
                        "runtime",
                        "reader-1",
                        "resume",
                        false)));
            save(a, "input.json", encode(Map.of("goal", goal, "question", q)));
            save(
                a,
                "context.json",
                encode(Map.of("system", system, "user", context, "pngImages", images)));
            trace.add(Map.of("model", choice.model()));
            save(
                a,
                "trace.jsonl",
                String.join(
                        "\n",
                        trace.stream()
                            .map(x -> new String(encode(x), StandardCharsets.UTF_8))
                            .toList())
                    .getBytes(StandardCharsets.UTF_8));
            return null;
          });
      error = "RESOURCE_UNAVAILABLE";
      validate(a, history, false);
      error = "MODEL_UNAVAILABLE";
      live.stage("等待模型响应");
      var result = runtime.stream(choice, system, context, images, live);
      live.stage("正在保存回答");
      error = "RESOURCE_UNAVAILABLE";
      tx.atomic(
          () -> {
            access.task(u, t, true);
            validate(a, history, true);
            save(a, "result.json", encode(result));
            long answer = message(c, "assistant", result.content());
            dao.copyReferences(answer, (Long) task.get("message"));
            for (var source : discoveries)
              dao.citeExternal(c, answer, source.title(), source.url());
            dao.finishRun(result.usage() == null ? null : result.usage().toString(), r);
            dao.finishTask(answer, t);
            return null;
          });
    } catch (Exception ex) {
      if (ex instanceof InterruptedException) {
        Thread.currentThread().interrupt();
        error = "INTERRUPTED";
      }
      if (ex instanceof HttpTimeoutException) error = "TIMEOUT";
      if (ex instanceof UncheckedIOException) error = "STORAGE_FAILURE";
      fail(a, error);
    } finally {
      streams.end(a);
    }
  }
}

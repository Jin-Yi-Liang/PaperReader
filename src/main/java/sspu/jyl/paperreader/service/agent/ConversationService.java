package sspu.jyl.paperreader.service.agent;

import static sspu.jyl.paperreader.domain.Checks.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.util.*;
import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.dao.ConversationDao;
import sspu.jyl.paperreader.domain.DocumentView.Anchor;
import sspu.jyl.paperreader.service.Transactions;
import sspu.jyl.paperreader.service.identity.AccountService;
import sspu.jyl.paperreader.service.reading.DocumentService;

@Service
public record ConversationService(
    ConversationDao dao,
    Transactions tx,
    AccountService accounts,
    DocumentService docs,
    ModelService models,
    ObjectMapper json,
    ExecutionService execution,
    AccessService access,
    AgentJobs jobs) {
  public List<Map<String, Object>> list(long uid) {
    return dao.list(uid);
  }

  public record Preferences(String title, Boolean pinned, Boolean archived) {}

  public void preferences(long uid, long id, Preferences change) {
    String title = change.title == null ? null : valid(change.title, 80);
    tx.atomic(() -> {
      dao.lockConversation(uid, id);
      dao.preferences(uid, id, title, change.pinned, change.archived);
      return null;
    });
  }

  public Map<String, Object> history(long uid, long id) {
    return tx.atomic(
        () -> {
          var c = dao.conversation(uid, id);
          var view = new LinkedHashMap<String, Object>();
          view.put("chat", c);
          view.put("messages", dao.visibleMessages(id));
          view.put("refs", dao.references(id));
          view.put("external", dao.externalSources(id));
          if (!accounts.isAdmin(uid)) return view;
          view.put("tasks", dao.tasks(id));
          view.put("runs", dao.runs(id));
          view.put("files", dao.files(id));
          return view;
        });
  }

  public record Ask(
      Long chat,
      Long item,
      Anchor anchor,
      String question,
      String goal,
      List<Long> items,
      boolean library,
      Long model,
      String chapter) {}

  private String locator(long uid, Ask a) throws IOException {
    if (a.anchor == null) return null;
    require(a.chat == null && a.item != null, "不能改变会话绑定");
    var view = docs.read(uid, a.item, a.anchor.fmt());
    view.resolve(a.anchor, true);
    return json.writeValueAsString(view.canonical(a.anchor));
  }

  public long ask(long uid, Ask a) throws IOException {
    String q = valid(a.question, 12000);
    require(
        a.goal != null
            && Set.of("CHAT", "ANALYZE", "RECOMMEND", "DISCOVER", "EXPLAIN").contains(a.goal),
        "任务类型错误");
    if (a.goal.equals("DISCOVER")) valid(q, 500);
    var choice = models.choose(uid, a.model);
    String locator = locator(uid, a);
    var attempt =
        tx.atomic(
            () -> {
              long c =
                  a.chat == null
                      ? dao.create(
                          uid, locator == null ? "GLOBAL" : "SELECTION", Materials.clip(q, 80))
                      : a.chat;
              var chat = dao.lockConversation(uid, c);
              var scope = new LinkedHashSet<Long>();
              Anchor bound = null;
              if ("SELECTION".equals(chat.get("kind"))) {
                require(
                    Set.of("CHAT", "EXPLAIN").contains(a.goal)
                        && !a.library
                        && (a.items == null || a.items.isEmpty()),
                    "选区会话仅使用原绑定");
                if (locator != null) {
                  var i = docs.item(uid, a.item);
                  String chapter = a.chapter == null || a.chapter.isBlank()
                      ? null : Materials.clip(a.chapter.strip(), 160);
                  dao.bindSelection(c, a.item, (String) i.get("title"), locator, chapter);
                }
                var ref = dao.selection(c);
                require(ref.get("item") != null, "原文已删除");
                scope.add(num(ref, "item"));
                try {
                  bound = json.readValue((String) ref.get("locator"), Anchor.class);
                } catch (IOException e) {
                  throw new IllegalStateException(e);
                }
              } else if (a.library) {
                for (var i : dao.accessibleItems(uid)) scope.add(num(i, "id"));
              } else if (a.items != null) scope.addAll(a.items);
              require(
                  !scope.contains(null)
                      && (!scope.isEmpty() || Set.of("CHAT", "DISCOVER").contains(a.goal)),
                  "请授权至少一篇论文");
              if (bound != null && bound.region() != null)
                require(models.vision().contains(choice.model()), "当前模型未启用视觉输入，请切换模型");
              long message = execution.message(c, "user", q);
              long t =
                  dao.createTask(
                      c, message, a.goal, choice.id(), choice.model(), choice.endpoint());
              for (long id : scope) {
                var item = docs.item(uid, id);
                var asset = docs.asset(uid, id, bound == null ? null : bound.fmt());
                require(bound == null || asset.get("hash").equals(bound.hash()), "原文已更新，请重新选择");
                dao.grantItem(
                    t,
                    id,
                    (String) asset.get("hash"),
                    (String) asset.get("fmt"),
                    (String) item.get("title"));
                dao.citeItem(c, message, id, (String) item.get("title"));
              }
              dao.snapshotSources(c);
              return execution.prepare(uid, t);
            });
    execution.start(attempt);
    return attempt.conversation();
  }

  public void controlReply(long uid, long chat, long message, String action) {
    var task = dao.taskForMessage(uid, chat, message);
    control(uid, num(task, "id"), action);
  }

  public void control(long uid, long id, String action) {
    if (action.equals("retry")) {
      execution.start(tx.atomic(() -> execution.prepare(uid, id)));
      return;
    }
    require(Set.of("cancel", "revoke").contains(action), "无效操作");
    var runs =
        tx.atomic(
            () -> {
              access.task(uid, id, true);
              if (action.equals("revoke")) {
                dao.revokeTask(id);
                dao.revokeGrants(id);
              }
              var pending = dao.lockRunningAttempts(id);
              dao.cancelTask(id);
              dao.cancelAttempts(id);
              return pending;
            });
    for (var run : runs) jobs.cancel(num(run, "id"));
  }

  public byte[] file(long uid, long run, String kind) throws IOException {
    accounts.checkAdmin(uid);
    var r = dao.fileForOwner(uid, run, kind);
    return execution.files().get((String) r.get("storage_key"));
  }
}

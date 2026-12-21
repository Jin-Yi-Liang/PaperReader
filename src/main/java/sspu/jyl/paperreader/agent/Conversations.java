package sspu.jyl.paperreader.agent;

import static sspu.jyl.paperreader.infra.Database.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.domain.DocumentView.Anchor;
import sspu.jyl.paperreader.infra.*;
import sspu.jyl.paperreader.reading.Documents;

@RestController
@RequestMapping("/api")
public record Conversations(
    Database db,
    Documents docs,
    Models models,
    ObjectMapper json,
    Execution execution,
    Access access,
    AgentJobs jobs) {
  @GetMapping("/chats")
  public Object list(@RequestAttribute long uid) {
    return db.rows(
        """
        select c.id,c.kind,c.title,
          exists(select 1 from agent_task t where t.conversation=c.id and t.status='RUNNING') running
        from conversation c where c.uid=?
        order by (select max(m.id) from message m where m.conversation=c.id and m.visible) desc,c.id desc
        """,
        uid);
  }

  @GetMapping("/chats/{id}")
  public Object history(@RequestAttribute long uid, @PathVariable long id) {
    return db.atomic(
        () -> {
          var c = db.one("select * from conversation where uid=? and id=?", uid, id);
          var view = new LinkedHashMap<String, Object>();
          view.put("chat", c);
          view.put(
              "messages",
              db.rows(
                  """
                  select m.id,m.seq,m.role_name,m.body,t.status reply_status,
                  (t.revoked or exists(select 1 from task_resource g where g.task=t.id
                    and (g.revoked or g.item is null))) revoked
                  from message m left join agent_task t on t.message=m.id and t.conversation=m.conversation
                  where m.conversation=? and m.visible order by m.seq
                  """,
                  id));
          view.put(
              "refs",
              db.rows(
                  "select id,conversation,message,item,title,locator,source_snapshot,resource_type"
                      + " from conversation_resource where conversation=? and external_url is null"
                      + " order by id",
                  id));
          view.put(
              "external",
              db.rows(
                  "select message,title,external_url url from conversation_resource where"
                      + " conversation=? and external_url is not null order by id",
                  id));
          if (!db.admin(uid)) return view;
          view.put(
              "tasks",
              db.rows(
                  """
select id,status,message,goal,model_name,error_code,
(revoked or exists(select 1 from task_resource g where g.task=t.id and (g.revoked or g.item is null))) revoked
from agent_task t where conversation=? order by id
""",
                  id));
          view.put(
              "runs",
              db.rows(
                  "select"
                      + " r.id,r.task,r.attempt,r.status,r.model_name,r.runtime_version,r.provider,r.usage_json,r.started,r.finished,r.error_code"
                      + " from agent_run r join agent_task t on t.id=r.task where t.conversation=?"
                      + " order by r.id",
                  id));
          view.put(
              "files",
              db.rows(
                  "select f.run_id,f.kind from run_file f join agent_run r on r.id=f.run_id join"
                      + " agent_task t on t.id=r.task where t.conversation=? order by"
                      + " f.run_id,f.kind",
                  id));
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
      Long model) {}

  private String locator(long uid, Ask a) throws IOException {
    if (a.anchor == null) return null;
    require(a.chat == null && a.item != null, "不能改变会话绑定");
    var view = docs.read(uid, a.item, a.anchor.fmt());
    view.resolve(a.anchor, true);
    return json.writeValueAsString(view.canonical(a.anchor));
  }

  @PostMapping("/ask")
  public long ask(@RequestAttribute long uid, @RequestBody Ask a) throws IOException {
    String q = valid(a.question, 12000);
    require(
        a.goal != null
            && Set.of("CHAT", "ANALYZE", "RECOMMEND", "DISCOVER", "EXPLAIN").contains(a.goal),
        "任务类型错误");
    if (a.goal.equals("DISCOVER")) valid(q, 500);
    var choice = models.choose(uid, a.model);
    String locator = locator(uid, a);
    var attempt =
        db.atomic(
            () -> {
              long c =
                  a.chat == null
                      ? db.insert(
                          "insert into conversation(uid,kind,title) values(?,?,?)",
                          uid,
                          locator == null ? "GLOBAL" : "SELECTION",
                          Materials.clip(q, 80))
                      : a.chat;
              var chat =
                  db.one("select * from conversation where uid=? and id=? for update", uid, c);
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
                  db.exec(
                      "insert into conversation_resource(conversation,item,title,locator)"
                          + " values(?,?,?,?)",
                      c,
                      a.item,
                      i.get("title"),
                      locator);
                }
                var ref =
                    db.one(
                        "select * from conversation_resource where conversation=? and message is"
                            + " null",
                        c);
                require(ref.get("item") != null, "原文已删除");
                scope.add(num(ref, "item"));
                try {
                  bound = json.readValue((String) ref.get("locator"), Anchor.class);
                } catch (IOException e) {
                  throw new IllegalStateException(e);
                }
              } else if (a.library) {
                for (var i :
                    db.rows(
                        "select i.id from item i left join paper p on p.id=i.paper where uid=? and"
                            + " (personal is not null or p.active) order by i.id",
                        uid)) scope.add(num(i, "id"));
              } else if (a.items != null) scope.addAll(a.items);
              require(
                  !scope.contains(null)
                      && (!scope.isEmpty() || Set.of("CHAT", "DISCOVER").contains(a.goal)),
                  "请授权至少一篇论文");
              if (bound != null && bound.region() != null)
                require(models.vision().contains(choice.model()), "当前模型未启用视觉输入，请切换模型");
              long message = execution.message(c, "user", q);
              long t =
                  db.insert(
                      "insert into"
                          + " agent_task(conversation,message,goal,model_id,model_name,endpoint,status)"
                          + " values(?,?,?,?,?,?,'NEW')",
                      c,
                      message,
                      a.goal,
                      choice.id(),
                      choice.model(),
                      choice.endpoint());
              for (long id : scope) {
                var item = docs.item(uid, id);
                var asset = docs.asset(uid, id, bound == null ? null : bound.fmt());
                require(bound == null || asset.get("hash").equals(bound.hash()), "原文已更新，请重新选择");
                db.exec(
                    "insert into task_resource(task,item,hash,fmt,title_snapshot)"
                        + " values(?,?,?,?,?)",
                    t,
                    id,
                    asset.get("hash"),
                    asset.get("fmt"),
                    item.get("title"));
                db.exec(
                    "insert into conversation_resource(conversation,message,item,title)"
                        + " values(?,?,?,?)",
                    c,
                    message,
                    id,
                    item.get("title"));
              }
              db.exec(
                  """
update conversation_resource r join item i on i.id=r.item
set r.source_snapshot=coalesce((select min(url) from source where paper=i.paper),'PRIVATE_PDF')
where r.conversation=? and r.source_snapshot is null
""",
                  c);
              return execution.prepare(uid, t);
            });
    execution.start(attempt);
    return attempt.conversation();
  }

  @PostMapping("/chats/{chat}/messages/{message}/{action}")
  public void controlReply(
      @RequestAttribute long uid,
      @PathVariable long chat,
      @PathVariable long message,
      @PathVariable String action) {
    var task =
        db.one(
            "select t.id from agent_task t join conversation c on c.id=t.conversation"
                + " where c.uid=? and c.id=? and t.message=?",
            uid, chat, message);
    control(uid, num(task, "id"), action);
  }

  @PostMapping("/tasks/{id}/{action}")
  public void control(
      @RequestAttribute long uid, @PathVariable long id, @PathVariable String action) {
    if (action.equals("retry")) {
      execution.start(db.atomic(() -> execution.prepare(uid, id)));
      return;
    }
    require(Set.of("cancel", "revoke").contains(action), "无效操作");
    var runs =
        db.atomic(
            () -> {
              access.task(uid, id, true);
              if (action.equals("revoke")) {
                db.exec("update agent_task set revoked=true where id=?", id);
                db.exec("update task_resource set revoked=true where task=?", id);
              }
              var pending =
                  db.rows(
                      "select id from agent_run where task=? and status='RUNNING' for update", id);
              db.exec(
                  "update agent_task set status='CANCELLED' where id=? and status='RUNNING'", id);
              db.exec(
                  "update agent_run set status='CANCELLED',finished=now(6) where task=? and"
                      + " status='RUNNING'",
                  id);
              return pending;
            });
    for (var run : runs) jobs.cancel(num(run, "id"));
  }

  @GetMapping(value = "/files/{run}/{kind}", produces = "application/octet-stream")
  public byte[] file(@RequestAttribute long uid, @PathVariable long run, @PathVariable String kind)
      throws IOException {
    db.checkAdmin(uid);
    var r =
        db.one(
            "select f.storage_key from run_file f join agent_run r on f.run_id=r.id join agent_task"
                + " t on t.id=r.task join conversation c on c.id=t.conversation where c.uid=? and"
                + " f.run_id=? and f.kind=?",
            uid,
            run,
            kind);
    return execution.files().get((String) r.get("storage_key"));
  }
}

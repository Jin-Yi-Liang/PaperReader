package sspu.jyl.paperreader.agent;

import static sspu.jyl.paperreader.infra.Database.*;

import java.util.*;
import org.springframework.stereotype.Component;
import sspu.jyl.paperreader.domain.Grant;
import sspu.jyl.paperreader.infra.Database;

/** Revalidate an attempt before each tool call, before dispatch and before recording an answer. */
@Component
record Access(Database db) {
  Map<String, Object> task(long u, long t, boolean lock) {
    return db.one(
        """
        select t.*,m.body,c.kind from agent_task t
        join conversation c on c.id=t.conversation
        join message m on m.id=t.message and m.conversation=c.id
        where t.id=? and c.uid=?
        """
            + (lock ? " for update" : ""),
        t,
        u);
  }

  private static final String GRANTS =
      """
      select g.item,g.fmt,g.hash,g.revoked,coalesce(a.hash,f.hash) actual
      from task_resource g
      left join item i on i.id=g.item and i.uid=?
      left join paper p on p.id=i.paper and p.active
      left join asset a on a.paper=p.id and a.fmt=g.fmt
      left join personal f on f.id=i.personal and f.uid=i.uid and g.fmt='PDF'
      where g.task=?
      """;

  private List<Grant> readGrants(long uid, long task, Long only, boolean lock) {
    String query =
        GRANTS
            + (only == null ? "" : " and g.item=?")
            + " order by g.id"
            + (lock ? " for share" : "");
    var rows = only == null ? db.rows(query, uid, task) : db.rows(query, uid, task, only);
    if (only != null) require(rows.size() == 1, "未授权的论文");
    List<Grant> grants = new ArrayList<>();
    for (var g : rows) {
      require(g.get("item") != null, "授权已失效");
      long id = num(g, "item");
      var grant =
          new Grant(
              id,
              (String) g.get("fmt"),
              (String) g.get("hash"),
              Boolean.TRUE.equals(g.get("revoked")));
      require(grant.allows(only == null ? id : only, (String) g.get("actual")), "已撤销授权或原文变化");
      grants.add(grant);
    }
    return grants;
  }

  List<Grant> eligible(long uid, long task) {
    var t = task(uid, task, true);
    require(!Boolean.TRUE.equals(t.get("revoked")), "授权已撤销");
    db.one("select id from account where id=? and enabled for share", uid);
    return readGrants(uid, task, null, true);
  }

  List<Grant> current(long uid, long task, long run, Long item, boolean lock) {
    db.one(
        """
        select r.id from agent_run r
        join agent_task t on t.id=r.task and t.status='RUNNING' and not t.revoked
        join conversation c on c.id=t.conversation
        join account u on u.id=c.uid and u.enabled
        where u.id=? and t.id=? and r.id=? and r.status='RUNNING'
        """
            + (lock ? " for update" : ""),
        uid,
        task,
        run);
    return readGrants(uid, task, item, lock);
  }

  record Previous(Long task, List<Map<String, Object>> messages) {}

  /**
   * A revoked ancestor taints any answer derived from it. Never carry such text into another run.
   */
  Previous history(long c, long before, boolean lock) {
    var rows =
        db.rows(
            """
            select t.id,t.previous_task,t.revoked,t.goal,t.message,t.answer_message,
            exists(select 1 from task_resource g where g.task=t.id and (
              g.revoked or g.item is null or not exists (
               select 1 from task_resource allowed where allowed.task=? and not allowed.revoked
                and allowed.item=g.item and allowed.fmt=g.fmt and allowed.hash=g.hash
              ))) unavailable
            from agent_task t where t.conversation=? and t.id<? and t.status='DONE'
            and t.answer_message is not null order by t.id desc
            """
                + (lock ? " for share" : ""),
            before,
            c,
            before);
    if (rows.isEmpty()) return new Previous(null, List.of());
    Long last = num(rows.get(0), "id"), cursor = last;
    List<Long> messages = new ArrayList<>();
    for (var row : rows) {
      if (cursor == null) break;
      if (cursor != num(row, "id")) continue;
      if (Boolean.TRUE.equals(row.get("revoked"))
          || "DISCOVER".equals(row.get("goal"))
          || num(row, "unavailable") != 0) return new Previous(null, List.of());
      if (messages.size() < 8) {
        messages.add(num(row, "message"));
        messages.add(num(row, "answer_message"));
      }
      cursor = (Long) row.get("previous_task");
    }
    if (cursor != null || messages.isEmpty()) return new Previous(null, List.of());
    String ids = String.join(",", messages.stream().map(Object::toString).toList());
    var visible =
        db.rows(
            "select role_name,body from message where conversation=? and visible and id in ("
                + ids
                + ") order by seq",
            c);
    for (var msg : visible) msg.put("body", Materials.clip((String) msg.get("body"), 2500));
    return new Previous(last, visible);
  }
}

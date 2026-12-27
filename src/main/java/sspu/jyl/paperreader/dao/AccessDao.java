package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class AccessDao {
  private final Sql db;

  public AccessDao(Sql db) {
    this.db = db;
  }

  public Map<String, Object> task(long task, long uid, boolean lock) {
    return db.one(
        """
        select t.*,m.body,c.kind from agent_task t
        join conversation c on c.id=t.conversation
        join message m on m.id=t.message and m.conversation=c.id
        where t.id=? and c.uid=?
        """
            + (lock ? " for update" : ""),
        task,
        uid);
  }

  public void lockAccount(long uid) {
    db.one("select id from account where id=? and enabled for share", uid);
  }

  public void requireRunning(long uid, long task, long run, boolean lock) {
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
  }

  public List<Map<String, Object>> ancestors(long before, long conversation, boolean lock) {
    return db.rows(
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
        conversation,
        before);
  }

  public List<Map<String, Object>> visibleMessages(long conversation, List<Long> messages) {
    var args = new ArrayList<Object>();
    args.add(conversation);
    args.addAll(messages);
    String ids = String.join(",", Collections.nCopies(messages.size(), "?"));
    return db.rows(
        "select role_name,body from message where conversation=? and visible and id in ("
            + ids
            + ") order by seq",
        args.toArray());
  }

  private static final String GRANTS =
      """
      select g.item,g.fmt,g.hash,g.revoked,coalesce(a.hash,f.hash) actual
      from task_resource g
      left join item i on i.id=g.item and i.uid=? and i.deleted_at is null
      left join paper p on p.id=i.paper and p.active
      left join asset a on a.paper=p.id and a.fmt=g.fmt
      left join personal f on f.id=i.personal and f.uid=i.uid and g.fmt='PDF'
      where g.task=?
      """;

  public List<Map<String, Object>> grants(long uid, long task, Long only, boolean lock) {
    String query =
        GRANTS
            + (only == null ? "" : " and g.item=?")
            + " order by g.id"
            + (lock ? " for share" : "");
    return only == null ? db.rows(query, uid, task) : db.rows(query, uid, task, only);
  }
}

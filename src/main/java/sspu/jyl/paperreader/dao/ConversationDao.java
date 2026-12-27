package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class ConversationDao {
  private final Sql db;

  public ConversationDao(Sql db) {
    this.db = db;
  }

  public Map<String, Object> runForMessage(long uid, long chat, long message) {
    return db.one(
        """
        select t.id, r.id run_id from conversation c
          join agent_task t on t.conversation=c.id
          left join agent_run r on r.task=t.id and r.status='RUNNING'
        where c.uid=? and c.id=? and t.message=?
        """,
        uid,
        chat,
        message);
  }

  public List<Map<String, Object>> list(long uid) {
    return db.rows(
        """
select c.id,c.kind,c.title,c.renamed_title,c.pinned,c.archived,
  case when i.deleted_at is null then r.item end item,r.title paper_title,r.locator,r.chapter_title,
  (select json_arrayagg(x.item) from conversation_resource x
     join item f on f.id=x.item and f.uid=c.uid and f.deleted_at is null
     where x.conversation=c.id) related_items,
  (select m.body from message m where m.conversation=c.id and m.visible
    and m.role_name='user' order by m.seq limit 1) first_question,
  coalesce((select max(m.created) from message m where m.conversation=c.id and m.visible),
    (select max(a.started) from agent_task t join agent_run a on a.task=t.id
      where t.conversation=c.id)) activity,
  exists(select 1 from agent_task t where t.conversation=c.id
    and t.status in ('NEW','RUNNING')) running
from conversation c left join conversation_resource r on r.id=(
  select min(b.id) from conversation_resource b
    where b.conversation=c.id and b.message is null and b.locator is not null)
left join item i on i.id=r.item
where c.uid=?
order by c.pinned desc,
  (select max(m.id) from message m where m.conversation=c.id and m.visible) desc,c.id desc
""",
        uid);
  }

  public void preferences(long uid, long id, String title, Boolean pinned, Boolean archived) {
    db.exec(
        "update conversation set renamed_title=coalesce(?,renamed_title),"
            + " pinned=coalesce(?,pinned),archived=coalesce(?,archived) where uid=? and id=?",
        title, pinned, archived, uid, id);
  }

  public Map<String, Object> conversation(long uid, long conversation) {
    return db.one("select * from conversation where uid=? and id=?", uid, conversation);
  }

  public List<Map<String, Object>> visibleMessages(long conversation) {
    return db.rows(
        """
        select m.id,m.seq,m.role_name,m.body,t.status reply_status,
        (t.revoked or exists(select 1 from task_resource g where g.task=t.id
          and (g.revoked or g.item is null))) revoked
        from message m left join agent_task t on t.message=m.id and t.conversation=m.conversation
        where m.conversation=? and m.visible order by m.seq
        """,
        conversation);
  }

  public List<Map<String, Object>> references(long conversation) {
    return db.rows(
        "select r.id,r.conversation,r.message,case when i.deleted_at is null then r.item end item,"
            + " r.title,r.locator,r.chapter_title,r.source_snapshot,r.resource_type"
            + " from conversation_resource r left join item i on i.id=r.item"
            + " where r.conversation=? and r.external_url is null"
            + " order by r.id",
        conversation);
  }

  public List<Map<String, Object>> externalSources(long conversation) {
    return db.rows(
        "select message,title,external_url url from conversation_resource where"
            + " conversation=? and external_url is not null order by id",
        conversation);
  }

  public List<Map<String, Object>> tasks(long conversation) {
    return db.rows(
        """
select id,status,message,goal,model_name,error_code,
(revoked or exists(select 1 from task_resource g where g.task=t.id and (g.revoked or g.item is null))) revoked
from agent_task t where conversation=? order by id
""",
        conversation);
  }

  public List<Map<String, Object>> runs(long conversation) {
    return db.rows(
        "select"
            + " r.id,r.task,r.attempt,r.status,r.model_name,r.runtime_version,r.provider,r.usage_json,r.started,r.finished,r.error_code"
            + " from agent_run r join agent_task t on t.id=r.task where t.conversation=? order by"
            + " r.id",
        conversation);
  }

  public List<Map<String, Object>> files(long conversation) {
    return db.rows(
        "select f.run_id,f.kind from run_file f join agent_run r on r.id=f.run_id join"
            + " agent_task t on t.id=r.task where t.conversation=? order by"
            + " f.run_id,f.kind",
        conversation);
  }

  public long create(long uid, String kind, String title) {
    return db.insert("insert into conversation(uid,kind,title) values(?,?,?)", uid, kind, title);
  }

  public Map<String, Object> lockConversation(long uid, long conversation) {
    return db.one("select * from conversation where uid=? and id=? for update", uid, conversation);
  }

  public void bindSelection(
      long conversation, long item, String title, String locator, String chapter) {
    db.exec(
        "insert into conversation_resource(conversation,item,title,locator,chapter_title)"
            + " values(?,?,?,?,?)",
        conversation,
        item,
        title,
        locator,
        chapter);
  }

  public Map<String, Object> selection(long conversation) {
    return db.one(
        "select * from conversation_resource where conversation=? and message is" + " null",
        conversation);
  }

  public List<Map<String, Object>> accessibleItems(long uid) {
    return db.rows(
        "select i.id from item i left join paper p on p.id=i.paper where uid=? and i.deleted_at is null and"
            + " (personal is not null or p.active) order by i.id",
        uid);
  }

  public long createTask(
      long conversation, long message, String goal, long modelId, String model, String endpoint) {
    return db.insert(
        "insert into"
            + " agent_task(conversation,message,goal,model_id,model_name,endpoint,status)"
            + " values(?,?,?,?,?,?,'NEW')",
        conversation,
        message,
        goal,
        modelId,
        model,
        endpoint);
  }

  public void grantItem(long task, long item, String hash, String format, String title) {
    db.exec(
        "insert into task_resource(task,item,hash,fmt,title_snapshot)" + " values(?,?,?,?,?)",
        task,
        item,
        hash,
        format,
        title);
  }

  public void citeItem(long conversation, long message, long item, String title) {
    db.exec(
        "insert into conversation_resource(conversation,message,item,title)" + " values(?,?,?,?)",
        conversation,
        message,
        item,
        title);
  }

  public void snapshotSources(long conversation) {
    db.exec(
        """
update conversation_resource r join item i on i.id=r.item
set r.source_snapshot=coalesce((select min(url) from source where paper=i.paper),'PRIVATE_PDF')
where r.conversation=? and r.source_snapshot is null
""",
        conversation);
  }

  public Map<String, Object> taskForMessage(long uid, long conversation, long message) {
    return db.one(
        "select t.id from agent_task t join conversation c on c.id=t.conversation"
            + " where c.uid=? and c.id=? and t.message=?",
        uid,
        conversation,
        message);
  }

  public void revokeTask(long task) {
    db.exec("update agent_task set revoked=true where id=?", task);
  }

  public void revokeGrants(long task) {
    db.exec("update task_resource set revoked=true where task=?", task);
  }

  public List<Map<String, Object>> lockRunningAttempts(long task) {
    return db.rows("select id from agent_run where task=? and status='RUNNING' for update", task);
  }

  public void cancelTask(long task) {
    db.exec("update agent_task set status='CANCELLED' where id=? and status='RUNNING'", task);
  }

  public void cancelAttempts(long task) {
    db.exec(
        "update agent_run set status='CANCELLED',finished=now(6) where task=? and"
            + " status='RUNNING'",
        task);
  }

  public Map<String, Object> fileForOwner(long uid, long run, String kind) {
    return db.one(
        "select f.storage_key from run_file f join agent_run r on f.run_id=r.id join agent_task"
            + " t on t.id=r.task join conversation c on c.id=t.conversation where c.uid=? and"
            + " f.run_id=? and f.kind=?",
        uid,
        run,
        kind);
  }
}

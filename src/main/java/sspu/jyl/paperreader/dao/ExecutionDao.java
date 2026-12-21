package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class ExecutionDao {
  private final Sql db;

  public ExecutionDao(Sql db) {
    this.db = db;
  }

  public Map<String, Object> lockConversation(long conversation) {
    return db.one("select id from conversation where id=? for update", conversation);
  }

  public Map<String, Object> lastSequence(long conversation) {
    return db.one("select coalesce(max(seq),0) n from message where conversation=?", conversation);
  }

  public long appendMessage(long conversation, long seq, String role, String body) {
    return db.insert(
        "insert into message(conversation,seq,visible,role_name,body) values(?,?,true,?,?)",
        conversation,
        seq,
        role,
        body);
  }

  public List<Map<String, Object>> runningTasks(long conversation) {
    return db.rows(
        "select id from agent_task where conversation=? and status='RUNNING' for update",
        conversation);
  }

  public Map<String, Object> countAttempts(long task) {
    return db.one("select count(*) n from agent_run where task=?", task);
  }

  public void startTask(long task) {
    db.exec(
        "update agent_task set status='RUNNING',error_code=null,previous_task=null where id=?",
        task);
  }

  public long startAttempt(long task, long attempt, String model, long modelId, String endpoint) {
    return db.insert(
        "insert into agent_run(task,attempt,status,model_name,model_id,endpoint)"
            + " values(?,?,'RUNNING',?,?,?)",
        task,
        attempt,
        model,
        modelId,
        endpoint);
  }

  public void indexFile(long run, String kind, String storageKey) {
    db.exec("insert into run_file values(?,?,?)", run, kind, storageKey);
  }

  public int failAttempt(String code, long run) {
    return db.exec(
        "update agent_run set status='FAILED',error_code=?,finished=now(6) where id=?"
            + " and status='RUNNING'",
        code,
        run);
  }

  public List<Map<String, Object>> revokedItems(long task) {
    return db.rows(
        "select id from task_resource where task=? and (revoked or item is null) for" + " share",
        task);
  }

  public void failTask(String code, long task) {
    db.exec("update agent_task set status='FAILED',error_code=? where id=?", code, task);
  }

  public Map<String, Object> selection(long conversation, long item) {
    return db.one(
        "select locator from conversation_resource where conversation=? and message is"
            + " null and item=?",
        conversation,
        item);
  }

  public void recordPrevious(Long previous, long task) {
    db.exec("update agent_task set previous_task=? where id=?", previous, task);
  }

  public void copyReferences(long answer, long message) {
    db.exec(
        "insert into conversation_resource(conversation,message,item,title,source_snapshot)"
            + " select conversation,?,item,title,source_snapshot from conversation_resource"
            + " where message=?",
        answer,
        message);
  }

  public void citeExternal(long conversation, long answer, String title, String url) {
    db.exec(
        "insert into conversation_resource(conversation,message,title,external_url)"
            + " values(?,?,?,?)",
        conversation,
        answer,
        title,
        url);
  }

  public void finishRun(String usage, long run) {
    db.exec(
        "update agent_run set status='DONE',finished=now(6),usage_json=? where id=?", usage, run);
  }

  public void finishTask(long answer, long task) {
    db.exec("update agent_task set status='DONE',answer_message=? where id=?", answer, task);
  }
}

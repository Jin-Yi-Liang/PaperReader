package sspu.jyl.paperreader.service.agent;

import static sspu.jyl.paperreader.domain.Checks.*;

import java.util.*;
import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.dao.AccessDao;
import sspu.jyl.paperreader.domain.Grant;

/** Revalidate an attempt before each tool call, before dispatch and before recording an answer. */
@Service
record AccessService(AccessDao dao) {
  Map<String, Object> task(long u, long t, boolean lock) {
    return dao.task(t, u, lock);
  }

  private List<Grant> readGrants(long uid, long task, Long only, boolean lock) {
    var rows = dao.grants(uid, task, only, lock);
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
    dao.lockAccount(uid);
    return readGrants(uid, task, null, true);
  }

  List<Grant> current(long uid, long task, long run, Long item, boolean lock) {
    dao.requireRunning(uid, task, run, lock);
    return readGrants(uid, task, item, lock);
  }

  record Previous(Long task, List<Map<String, Object>> messages) {}

  /**
   * A revoked ancestor taints any answer derived from it. Never carry such text into another run.
   */
  Previous history(long c, long before, boolean lock) {
    var rows = dao.ancestors(before, c, lock);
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
    var visible = dao.visibleMessages(c, messages);
    for (var msg : visible) msg.put("body", Materials.clip((String) msg.get("body"), 2500));
    return new Previous(last, visible);
  }
}

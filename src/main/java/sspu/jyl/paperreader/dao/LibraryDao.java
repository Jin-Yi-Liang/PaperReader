package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class LibraryDao {
  private final Sql db;

  public LibraryDao(Sql db) {
    this.db = db;
  }

  public List<Map<String, Object>> folders(long uid) {
    return db.rows("select * from folder where uid=?", uid);
  }

  public List<Map<String, Object>> tags(long uid) {
    return db.rows("select * from tag where uid=?", uid);
  }

  public List<Map<String, Object>> folderLinks(long uid) {
    return db.rows("select f.* from folder_item f join item i on i.id=f.item"
        + " where f.uid=? and i.deleted_at is null", uid);
  }

  public List<Map<String, Object>> tagLinks(long uid) {
    return db.rows("select * from item_tag where uid=?", uid);
  }

  public void requireCategory(long id, long uid, boolean folder) {
    String table = folder ? "folder" : "tag";
    db.one("select id from " + table + " where id=? and uid=?", id, uid);
  }

  public void requireItem(long item, long uid) {
    db.one("select id from item where id=? and uid=? and deleted_at is null", item, uid);
  }

  public void linkTag(long uid, long tag, long item) {
    db.exec("insert into item_tag(uid,tag,item) values(?,?,?)", uid, tag, item);
  }

  public void unlink(long uid, long id, long item, boolean folder) {
    String table = folder ? "folder" : "tag";
    String link = folder ? "folder_item" : "item_tag";
    db.exec("delete from " + link + " where uid=? and " + table + "=? and item=?", uid, id, item);
  }

  public void link(long uid, long id, long item, boolean folder) {
    String link = folder ? "folder_item" : "item_tag";
    db.exec("insert into " + link + " values(?,?,?) on duplicate key update item=item", uid, id, item);
  }

  public void liftFolder(long uid, long id, Long parent) {
    if (parent != null)
      db.exec(
          "insert ignore into folder_item(uid,folder,item)"
              + " select uid,?,item from folder_item where uid=? and folder=?",
          parent, uid, id);
    db.exec("update folder set parent=? where uid=? and parent=?", parent, uid, id);
  }

  public void deleteCategory(long uid, long id, boolean folder) {
    String table = folder ? "folder" : "tag";
    db.exec("delete from " + table + " where uid=? and id=?", uid, id);
  }

  public Map<String, Object> parent(long uid, long id) {
    return db.one("select parent from folder where uid=? and id=?", uid, id);
  }

  public void createFolder(long uid, String name, Long parent) {
    db.exec("insert into folder(uid,name,parent) values(?,?,?)", uid, name, parent);
  }

  public void updateFolder(String name, Long parent, long id, long uid) {
    db.exec("update folder set name=?,parent=? where id=? and uid=?", name, parent, id, uid);
  }

  public long createTag(long uid, String name) {
    return db.insert("insert into tag(uid,name) values(?,?)", uid, name);
  }

  public void renameTag(String name, long id, long uid) {
    db.exec("update tag set name=? where id=? and uid=?", name, id, uid);
  }

  public void revokeGrants(long item) {
    db.exec("update task_resource set revoked=true where item=?", item);
  }

  public void queueRunFiles(long item) {
    db.exec(
        "insert ignore into cleanup(storage_key) select f.storage_key from run_file f join"
            + " agent_run r on r.id=f.run_id join task_resource t on t.task=r.task where"
            + " t.item=?",
        item);
  }

  public void removeRunFiles(long item) {
    db.exec(
        "delete f from run_file f join agent_run r on r.id=f.run_id join task_resource t on"
            + " t.task=r.task where t.item=?",
        item);
  }

  private static final String RECOVERABLE =
      "i.deleted_at > now() - interval 30 day and i.trash_closed_at is null";

  public boolean moveToTrash(long uid, long item) {
    return db.exec("update item set deleted_at=now(6),trash_closed_at=null"
        + " where uid=? and id=? and deleted_at is null", uid, item) == 1;
  }

  public List<Map<String, Object>> recentTrash(long uid) {
    return db.rows(
        """
        select i.id,i.paper,i.personal,i.deleted_at,coalesce(p.title,f.title) title
        from item i left join paper p on p.id=i.paper
        left join personal f on f.id=i.personal and f.uid=i.uid
        where i.uid=? and
        """ + RECOVERABLE + " order by i.deleted_at desc,i.id desc", uid);
  }

  public boolean restore(long uid, long item) {
    return db.exec("update item i set deleted_at=null,trash_closed_at=null where uid=? and id=? and "
        + RECOVERABLE, uid, item) == 1;
  }

  public void closeTrash(long uid, Long item) {
    var sql = "update item i set trash_closed_at=now(6) where uid=? and " + RECOVERABLE;
    if (item == null) db.exec(sql, uid);
    else db.exec(sql + " and id=?", uid, item);
  }

  static final String META =
      """
,(select group_concat(name order by seq separator ' · ') from author where paper=p.id) authors,
(select group_concat(concat(native_id,version)) from source where paper=p.id and platform='ARXIV') arxiv,
(select group_concat(val) from identifier where paper=p.id) doi,
(select group_concat(venue) from publication where paper=p.id) venue
""";

  // A search returns one row per edition. An unsaved hit has a paper id but no personal id.
  // Ownership always comes from the session, including on the left side of the outer join.
  public List<Map<String, Object>> catalog(
      long uid, String term, boolean discover, Set<Long> tags, boolean allTags, boolean includeInactive) {
    String owned =
        """
        select i.id,i.paper,i.personal,i.opened,coalesce(p.title,f.title) title,p.active
        """
            + META
            + """
              from item i left join personal f on f.id=i.personal and f.uid=i.uid
              left join paper p on p.id=i.paper where i.uid=? and i.deleted_at is null
              """;
    var args = new ArrayList<Object>();
    args.add(uid);
    if (tags != null && !tags.isEmpty()) {
      String matching = " from item_tag t where t.uid=i.uid and t.item=i.id and t.tag in ("
          + String.join(",", Collections.nCopies(tags.size(), "?")) + ")";
      owned += allTags ? " and (select count(*)" + matching + ")=?" : " and exists(select 1" + matching + ")";
      args.addAll(tags);
      if (allTags) args.add(tags.size());
    } else if (discover || !term.isEmpty()) {
      owned +=
          """
          union all
          select null,p.id,null,null,p.title,p.active
          """
              + META
              + """
                from paper p where (p.active or ?) and not exists
                (select 1 from item i where i.uid=? and i.paper=p.id and
                  (i.deleted_at is null or (i.deleted_at > now() - interval 30 day and i.trash_closed_at is null)))
                """;
      args.add(includeInactive);
      args.add(uid);
    }
    String sql = "select * from (" + owned + ") as catalog";
    if (!term.isEmpty()) {
      sql += " where locate(?,lower(concat_ws(' ',title,authors,arxiv,doi,venue)))>0";
      args.add(term);
    }
    sql += " order by id is null, opened desc, id desc, paper desc";
    return db.rows(sql, args.toArray());
  }
}

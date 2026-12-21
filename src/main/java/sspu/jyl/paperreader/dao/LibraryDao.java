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
    return db.rows("select * from folder_item where uid=?", uid);
  }

  public List<Map<String, Object>> tagLinks(long uid) {
    return db.rows("select * from item_tag where uid=?", uid);
  }

  public void requireCategory(long id, long uid, boolean folder) {
    String table = folder ? "folder" : "tag";
    db.one("select id from " + table + " where id=? and uid=?", id, uid);
  }

  public void requireItem(long item, long uid) {
    db.one("select id from item where id=? and uid=?", item, uid);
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
    db.exec("insert into " + link + " values(?,?,?)", uid, id, item);
  }

  public void detachChildren(long uid, long parent) {
    db.exec("update folder set parent=null where uid=? and parent=?", uid, parent);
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

  public Map<String, Object> lockItem(long uid, long item) {
    return db.one("select personal from item where uid=? and id=? for update", uid, item);
  }

  public void deleteItem(long item, long uid) {
    db.exec("delete from item where id=? and uid=?", item, uid);
  }

  public void queuePrivate(long uid, long personal) {
    db.exec(
        "insert into cleanup(storage_key) select storage_key from personal where uid=? and"
            + " id=?",
        uid,
        personal);
  }

  public void deletePrivate(long personal, long uid) {
    db.exec("delete from personal where id=? and uid=?", personal, uid);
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
      long uid, String term, boolean discover, Set<Long> tags, boolean includeInactive) {
    String owned =
        """
        select i.id,i.paper,i.personal,i.opened,coalesce(p.title,f.title) title,p.active
        """
            + META
            + """
              from item i left join personal f on f.id=i.personal and f.uid=i.uid
              left join paper p on p.id=i.paper where i.uid=?
              """;
    var args = new ArrayList<Object>();
    args.add(uid);
    if (tags != null && !tags.isEmpty()) {
      owned +=
          " and exists(select 1 from item_tag t where t.uid=i.uid and t.item=i.id and t.tag in ("
              + String.join(",", Collections.nCopies(tags.size(), "?"))
              + "))";
      args.addAll(tags);
    } else if (discover || !term.isEmpty()) {
      owned +=
          """
          union all
          select null,p.id,null,null,p.title,p.active
          """
              + META
              + """
                from paper p where (p.active or ?) and not exists
                (select 1 from item i where i.uid=? and i.paper=p.id)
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

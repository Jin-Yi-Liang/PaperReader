package sspu.jyl.paperreader.library;

import static sspu.jyl.paperreader.infra.Database.*;

import java.util.*;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.infra.*;

@RestController
@RequestMapping("/api")
public record Library(Database db) {
  static final String META =
      """
,(select group_concat(name order by seq separator ' · ') from author where paper=p.id) authors,
(select group_concat(concat(native_id,version)) from source where paper=p.id and platform='ARXIV') arxiv,
(select group_concat(val) from identifier where paper=p.id) doi,
(select group_concat(venue) from publication where paper=p.id) venue
""";

  // A search returns one row per edition. An unsaved hit has a paper id but no personal id.
  // Ownership always comes from the session, including on the left side of the outer join.
  @GetMapping("/library")
  public Object list(
      @RequestAttribute long uid,
      @RequestParam(defaultValue = "") String query,
      @RequestParam(defaultValue = "false") boolean discover,
      @RequestParam(name = "tag", required = false) Set<Long> tags) {
    String term = query.strip().toLowerCase(Locale.ROOT);
    require(term.length() <= 500, "搜索内容过长");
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
      args.add(db.admin(uid));
      args.add(uid);
    }
    String sql = "select * from (" + owned + ") as catalog";
    if (!term.isEmpty()) {
      sql += " where locate(?,lower(concat_ws(' ',title,authors,arxiv,doi,venue)))>0";
      args.add(term);
    }
    sql += " order by id is null, opened desc, id desc, paper desc";
    return Map.of(
        "items",
        db.rows(sql, args.toArray()),
        "folders",
        db.rows("select * from folder where uid=?", uid),
        "tags",
        db.rows("select * from tag where uid=?", uid),
        "foldersOf",
        db.rows("select * from folder_item where uid=?", uid),
        "tagsOf",
        db.rows("select * from item_tag where uid=?", uid));
  }

  public record Category(
      String type, Long id, String name, Long parent, Long item, boolean remove) {}

  @PostMapping("/category")
  public void change(@RequestAttribute long uid, @RequestBody Category c) {
    db.atomic(
        () -> {
          db.lock(uid);
          require("folder".equals(c.type) || "tag".equals(c.type), "分类类型无效");
          require(c.id != null || !c.remove, "缺少分类");
          boolean folder = "folder".equals(c.type);
          String table = folder ? "folder" : "tag", link = folder ? "folder_item" : "item_tag";
          if (c.id != null) db.one("select id from " + table + " where id=? and uid=?", c.id, uid);
          if (c.item != null) {
            db.one("select id from item where id=? and uid=?", c.item, uid);
            if (c.id == null) {
              require(!folder, "缺少文件夹");
              long tag = db.insert("insert into tag(uid,name) values(?,?)", uid, valid(c.name, 150));
              db.exec("insert into item_tag(uid,tag,item) values(?,?,?)", uid, tag, c.item);
            } else if (c.remove)
              db.exec(
                  "delete from " + link + " where uid=? and " + table + "=? and item=?",
                  uid,
                  c.id,
                  c.item);
            else db.exec("insert into " + link + " values(?,?,?)", uid, c.id, c.item);
          } else if (c.remove) {
            if (folder)
              db.exec("update folder set parent=null where uid=? and parent=?", uid, c.id);
            db.exec("delete from " + table + " where uid=? and id=?", uid, c.id);
          } else {
            String name = valid(c.name, 150);
            if (folder) {
              require(
                  sspu.jyl.paperreader.domain.FolderTree.mayMove(
                      c.id,
                      c.parent,
                      p ->
                          (Long)
                              db.one("select parent from folder where uid=? and id=?", uid, p)
                                  .get("parent")),
                  "文件夹不能成环");
              if (c.id == null)
                db.exec("insert into folder(uid,name,parent) values(?,?,?)", uid, name, c.parent);
              else
                db.exec(
                    "update folder set name=?,parent=? where id=? and uid=?",
                    name,
                    c.parent,
                    c.id,
                    uid);
            } else if (c.id == null) db.exec("insert into tag(uid,name) values(?,?)", uid, name);
            else db.exec("update tag set name=? where id=? and uid=?", name, c.id, uid);
          }
          return null;
        });
  }

  static void invalidate(Database db, long id, boolean purge) {
    db.exec("update task_resource set revoked=true where item=?", id);
    if (purge) {
      db.exec(
          "insert ignore into cleanup(storage_key) select f.storage_key from run_file f join"
              + " agent_run r on r.id=f.run_id join task_resource t on t.task=r.task where"
              + " t.item=?",
          id);
      db.exec(
          "delete f from run_file f join agent_run r on r.id=f.run_id join task_resource t on"
              + " t.task=r.task where t.item=?",
          id);
    }
  }

  @DeleteMapping("/items/{id}")
  public void remove(@RequestAttribute long uid, @PathVariable long id) {
    db.atomic(
        () -> {
          var personal =
              db.one("select personal from item where uid=? and id=? for update", uid, id)
                  .get("personal");
          invalidate(db, id, true);
          db.exec("delete from item where id=? and uid=?", id, uid);
          if (personal != null) {
            db.exec(
                "insert into cleanup(storage_key) select storage_key from personal where uid=? and"
                    + " id=?",
                uid,
                personal);
            db.exec("delete from personal where id=? and uid=?", personal, uid);
          }
          return null;
        });
  }
}

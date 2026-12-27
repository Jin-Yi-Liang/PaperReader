package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class DocumentDao {
  private final Sql db;

  public DocumentDao(Sql db) {
    this.db = db;
  }

  public Map<String, Object> ownedItem(long uid, long item) {
    return db.one(
        "select i.*,coalesce(p.title,f.title) title from item i left join paper p on p.id=i.paper"
            + " left join personal f on f.id=i.personal where i.uid=? and i.id=? and i.deleted_at is null and (p.active or"
            + " i.personal is not null)",
        uid,
        item);
  }

  public List<Map<String, Object>> privateAsset(long uid, long personal) {
    return db.rows(
        "select 'PDF' fmt,hash,storage_key from personal where uid=? and id=?", uid, personal);
  }

  public List<Map<String, Object>> sharedAssets(long paper) {
    return db.rows("select fmt,hash,storage_key from asset where paper=? order by fmt", paper);
  }

  public Map<String, Object> arxivSource(long paper) {
    return db.one("select url from source where paper=? and platform='ARXIV'", paper);
  }
}

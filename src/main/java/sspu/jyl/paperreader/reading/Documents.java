package sspu.jyl.paperreader.reading;

import static sspu.jyl.paperreader.infra.Database.*;

import java.io.*;
import java.util.*;
import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.domain.DocumentView;
import sspu.jyl.paperreader.infra.*;

@Service
public record Documents(Database db, Storage files) {
  public Map<String, Object> item(long uid, long id) {
    return db.one(
        "select i.*,coalesce(p.title,f.title) title from item i left join paper p on p.id=i.paper"
            + " left join personal f on f.id=i.personal where i.uid=? and i.id=? and (p.active or"
            + " i.personal is not null)",
        uid,
        id);
  }

  public List<Map<String, Object>> assets(long uid, long id) {
    var i = item(uid, id);
    if (i.get("personal") != null)
      return db.rows(
          "select 'PDF' fmt,hash,storage_key from personal where uid=? and id=?",
          uid,
          i.get("personal"));
    return db.rows(
        "select fmt,hash,storage_key from asset where paper=? order by fmt", i.get("paper"));
  }

  public Map<String, Object> asset(long uid, long id, String fmt) {
    var a = assets(uid, id);
    for (var r : a) if (fmt == null || fmt.equals(r.get("fmt"))) return r;
    throw new org.springframework.web.server.ResponseStatusException(
        org.springframework.http.HttpStatus.BAD_REQUEST, "无可用格式");
  }

  public byte[] bytes(Map<String, Object> a) throws IOException {
    byte[] data = files.get((String) a.get("storage_key"));
    require(Storage.hash(data).equals(a.get("hash")), "资源校验失败");
    return data;
  }

  public DocumentView read(long uid, long id, String fmt) throws IOException {
    var a = asset(uid, id, fmt);
    String key = (String) a.get("storage_key");
    var cached = views.get(key);
    if (cached != null && cached.hash().equals(a.get("hash"))) return cached;
    byte[] b = bytes(a);
    var blocks =
        a.get("fmt").equals("PDF")
            ? PdfBlocks.extract(b)
            : HtmlBlocks.extract(
                b,
                (String)
                    db.one(
                            "select url from source where paper=? and platform='ARXIV'",
                            item(uid, id).get("paper"))
                        .get("url"));
    var result = new DocumentView((String) a.get("fmt"), (String) a.get("hash"), blocks);
    views.put(key, result);
    return result;
  }

  // Only parsed blocks are cached. Ownership and active status are re-checked on every read.
  private static final Map<String, DocumentView> views =
      Collections.synchronizedMap(
          new LinkedHashMap<>(16, .75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, DocumentView> first) {
              return size() > 8;
            }
          });
}

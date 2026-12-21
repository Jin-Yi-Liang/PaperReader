package sspu.jyl.paperreader.service.reading;

import static sspu.jyl.paperreader.domain.Checks.*;

import java.io.*;
import java.util.*;
import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.dao.DocumentDao;
import sspu.jyl.paperreader.domain.DocumentView;
import sspu.jyl.paperreader.infra.Storage;
import sspu.jyl.paperreader.service.storage.StorageService;

@Service
public record DocumentService(DocumentDao dao, StorageService files) {
  public Map<String, Object> item(long uid, long id) {
    return dao.ownedItem(uid, id);
  }

  public List<Map<String, Object>> assets(long uid, long id) {
    var i = item(uid, id);
    if (i.get("personal") != null) return dao.privateAsset(uid, (Long) i.get("personal"));
    return dao.sharedAssets((Long) i.get("paper"));
  }

  public Map<String, Object> asset(long uid, long id, String fmt) {
    var a = assets(uid, id);
    for (var r : a) if (fmt == null || fmt.equals(r.get("fmt"))) return r;
    throw new sspu.jyl.paperreader.domain.InvalidInput("无可用格式");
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
                b, (String) dao.arxivSource((Long) item(uid, id).get("paper")).get("url"));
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

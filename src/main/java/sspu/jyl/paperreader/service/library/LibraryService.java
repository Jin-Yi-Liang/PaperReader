package sspu.jyl.paperreader.service.library;

import static sspu.jyl.paperreader.domain.Checks.*;

import java.util.*;
import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.dao.AccountDao;
import sspu.jyl.paperreader.dao.LibraryDao;
import sspu.jyl.paperreader.service.Transactions;
import sspu.jyl.paperreader.service.identity.AccountService;

@Service
public record LibraryService(
    LibraryDao dao, Transactions tx, AccountDao accountDao, AccountService accounts) {
  public Map<String, Object> list(long uid, String query, boolean discover, Set<Long> tags) {
    String term = query.strip().toLowerCase(Locale.ROOT);
    require(term.length() <= 500, "搜索内容过长");
    return Map.of(
        "items",
        dao.catalog(uid, term, discover, tags, accounts.isAdmin(uid)),
        "folders",
        dao.folders(uid),
        "tags",
        dao.tags(uid),
        "foldersOf",
        dao.folderLinks(uid),
        "tagsOf",
        dao.tagLinks(uid));
  }

  public record Category(
      String type, Long id, String name, Long parent, Long item, boolean remove) {}

  public void change(long uid, Category c) {
    tx.atomic(
        () -> {
          accountDao.lock(uid);
          require("folder".equals(c.type) || "tag".equals(c.type), "分类类型无效");
          require(c.id != null || !c.remove, "缺少分类");
          boolean folder = "folder".equals(c.type);
          if (c.id != null) dao.requireCategory(c.id, uid, folder);
          if (c.item != null) {
            dao.requireItem(c.item, uid);
            if (c.id == null) {
              require(!folder, "缺少文件夹");
              long tag = dao.createTag(uid, valid(c.name, 150));
              dao.linkTag(uid, tag, c.item);
            } else if (c.remove) dao.unlink(uid, c.id, c.item, folder);
            else dao.link(uid, c.id, c.item, folder);
          } else if (c.remove) {
            if (folder) dao.detachChildren(uid, c.id);
            dao.deleteCategory(uid, c.id, folder);
          } else {
            String name = valid(c.name, 150);
            if (folder) {
              require(
                  sspu.jyl.paperreader.domain.FolderTree.mayMove(
                      c.id, c.parent, p -> (Long) dao.parent(uid, p).get("parent")),
                  "文件夹不能成环");
              if (c.id == null) dao.createFolder(uid, name, c.parent);
              else dao.updateFolder(name, c.parent, c.id, uid);
            } else if (c.id == null) dao.createTag(uid, name);
            else dao.renameTag(name, c.id, uid);
          }
          return null;
        });
  }

  void invalidate(long id, boolean purge) {
    dao.revokeGrants(id);
    if (purge) {
      dao.queueRunFiles(id);
      dao.removeRunFiles(id);
    }
  }

  public void remove(long uid, long id) {
    tx.atomic(
        () -> {
          Long personal = (Long) dao.lockItem(uid, id).get("personal");
          invalidate(id, true);
          dao.deleteItem(id, uid);
          if (personal != null) {
            dao.queuePrivate(uid, personal);
            dao.deletePrivate(personal, uid);
          }
          return null;
        });
  }
}

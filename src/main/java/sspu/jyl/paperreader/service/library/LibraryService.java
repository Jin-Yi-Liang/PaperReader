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
  public Map<String, Object> list(long uid, String query, boolean discover, Set<Long> tags, boolean allTags) {
    String term = query.strip().toLowerCase(Locale.ROOT);
    require(term.length() <= 500, "搜索内容过长");
    return Map.of(
        "items",
        dao.catalog(uid, term, discover, tags, allTags, accounts.isAdmin(uid)),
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
            if (folder) dao.liftFolder(uid, c.id, (Long) dao.parent(uid, c.id).get("parent"));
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
    batch(uid, new Batch(Set.of(id), null, true));
  }

  public record Batch(Set<Long> items, Long folder, boolean trash) {}

  public void batch(long uid, Batch request) {
    require(request.items != null && !request.items.isEmpty() && request.items.size() <= 500
        && request.items.stream().allMatch(Objects::nonNull), "请选择 1 至 500 篇文献");
    require(request.trash != (request.folder != null), "请选择归档位置或移入最近删除");
    tx.atomic(() -> {
      accountDao.lock(uid);
      if (request.folder != null) dao.requireCategory(request.folder, uid, true);
      for (long id : new TreeSet<>(request.items)) {
        dao.requireItem(id, uid);
        if (request.trash) moveToTrash(uid, id);
        else dao.link(uid, request.folder, id, true);
      }
      return null;
    });
  }

  private void moveToTrash(long uid, long id) {
    if (dao.moveToTrash(uid, id)) invalidate(id, true);
  }

  public List<Map<String, Object>> trash(long uid) {
    return dao.recentTrash(uid);
  }

  public record TrashChange(Long item, boolean restore) {}

  public void trash(long uid, TrashChange request) {
    tx.atomic(() -> {
      accountDao.lock(uid);
      if (request.restore) {
        require(request.item != null && dao.restore(uid, request.item), "文献已无法恢复");
      } else dao.closeTrash(uid, request.item);
      return null;
    });
  }

  private record FolderBranch(List<Long> folders, Set<Long> items, long shared) {}

  private FolderBranch branch(long uid, long folder) {
    dao.requireCategory(folder, uid, true);
    var children = new HashMap<Long, List<Long>>();
    for (var row : dao.folders(uid)) {
      Long parent = (Long) row.get("parent");
      if (parent != null) children.computeIfAbsent(parent, k -> new ArrayList<>()).add(num(row, "id"));
    }
    var branch = new ArrayList<Long>();
    branch.add(folder);
    for (int i = 0; i < branch.size(); i++)
      branch.addAll(children.getOrDefault(branch.get(i), List.of()));
    var inside = new HashSet<>(branch);
    var items = new TreeSet<Long>();
    var outside = new HashSet<Long>();
    for (var link : dao.folderLinks(uid)) {
      long id = num(link, "item");
      if (inside.contains(num(link, "folder"))) items.add(id);
      else outside.add(id);
    }
    return new FolderBranch(branch, items, items.stream().filter(outside::contains).count());
  }

  public Map<String, Object> folderImpact(long uid, long folder) {
    return tx.atomic(() -> {
      accountDao.lock(uid);
      var branch = branch(uid, folder);
      return Map.of("folders", branch.folders.size(), "items", branch.items.size(), "shared", branch.shared);
    });
  }

  public record FolderRemoval(boolean tree) {}

  public void removeFolder(long uid, long folder, FolderRemoval request) {
    if (!request.tree) {
      change(uid, new Category("folder", folder, null, null, null, true));
      return;
    }
    tx.atomic(() -> {
      accountDao.lock(uid);
      var branch = branch(uid, folder);
      for (long item : branch.items) moveToTrash(uid, item);
      var reversed = new ArrayList<>(branch.folders);
      Collections.reverse(reversed);
      for (long id : reversed) dao.deleteCategory(uid, id, true);
      return null;
    });
  }
}

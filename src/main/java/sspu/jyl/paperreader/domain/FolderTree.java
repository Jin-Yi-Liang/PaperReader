package sspu.jyl.paperreader.domain;

import java.util.*;
import java.util.function.Function;

/** The owning account must be locked while reading the parent chain. */
public final class FolderTree {
  private FolderTree() {}

  public static boolean mayMove(Long moving, Long parent, Function<Long, Long> parentOf) {
    Set<Long> visited = new HashSet<>();
    for (Long p = parent; p != null; p = parentOf.apply(p))
      if (p.equals(moving) || !visited.add(p)) return false;
    return true;
  }
}

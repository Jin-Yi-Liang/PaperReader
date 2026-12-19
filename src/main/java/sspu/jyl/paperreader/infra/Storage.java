package sspu.jyl.paperreader.infra;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.*;

@Component
@EnableScheduling
public class Storage {
  final Path root;
  final Database db;

  public Storage(@Value("${STORAGE}") String root, Database db) throws IOException {
    if (root.isBlank()) throw new IllegalArgumentException("STORAGE is required");
    this.root = Files.createDirectories(Path.of(root).toAbsolutePath().normalize()).toRealPath();
    this.db = db;
  }

  public static String hash(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  Path path(String key) {
    Path relative = Path.of(key);
    if (relative.isAbsolute() || relative.toString().isBlank())
      throw new IllegalArgumentException();
    Path p = root;
    for (Path component : relative) {
      if (component.toString().equals("..") || component.toString().equals("."))
        throw new IllegalArgumentException();
      p = p.resolve(component);
      if (Files.isSymbolicLink(p)) throw new IllegalArgumentException();
    }
    return p;
  }

  public byte[] get(String key) throws IOException {
    return Files.readAllBytes(path(key));
  }

  public String put(String prefix, byte[] bytes) {
    String key = prefix + "/" + UUID.randomUUID();
    Path p = path(key);
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          public void afterCompletion(int status) {
            if (status != STATUS_ROLLED_BACK) return;
            try {
              Files.deleteIfExists(p);
            } catch (IOException e) {
              // The enclosing transaction is already rolled back; persist a retry independently.
              var retry = new TransactionTemplate(db.tx().getTransactionManager());
              retry.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
              retry.executeWithoutResult(
                  s -> db.exec("insert ignore into cleanup(storage_key) values(?)", key));
            }
          }
        });
    try {
      Files.createDirectories(p.getParent());
      if (Files.getFileStore(root).supportsFileAttributeView("posix")) {
        Files.createFile(
            p, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.write(p, bytes, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
      } else Files.write(p, bytes, StandardOpenOption.CREATE_NEW);
      return key;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Scheduled(fixedDelay = 3000)
  public void clean() {
    for (var r :
        db.rows(
            "select storage_key from cleanup where next_attempt<=now(6) order by next_attempt limit"
                + " 100")) {
      String k = (String) r.get("storage_key");
      try {
        Files.deleteIfExists(path(k));
        db.exec("delete from cleanup where storage_key=?", k);
      } catch (IOException | IllegalArgumentException e) {
        db.exec(
            "update cleanup set attempts=attempts+1,"
                + " next_attempt=timestampadd(second,least(attempts*10,3600),now(6)) where"
                + " storage_key=?",
            k);
      }
    }
  }
}

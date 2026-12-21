package sspu.jyl.paperreader.infra;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class Storage {
  private final Path root;

  public Storage(@Value("${STORAGE}") String root) throws IOException {
    if (root.isBlank()) throw new IllegalArgumentException("STORAGE is required");
    this.root = Files.createDirectories(Path.of(root).toAbsolutePath().normalize()).toRealPath();
  }

  public static String hash(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private Path path(String key) {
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

  public void write(String key, byte[] bytes) {
    Path p = path(key);
    try {
      Files.createDirectories(p.getParent());
      if (Files.getFileStore(root).supportsFileAttributeView("posix")) {
        Files.createFile(
            p, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.write(p, bytes, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
      } else Files.write(p, bytes, StandardOpenOption.CREATE_NEW);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public void delete(String key) throws IOException {
    Files.deleteIfExists(path(key));
  }
}

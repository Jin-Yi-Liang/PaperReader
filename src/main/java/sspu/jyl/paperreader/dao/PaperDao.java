package sspu.jyl.paperreader.dao;

import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Repository
public class PaperDao {
    private final Path root=Path.of("papers");

    public void save(String id,String html) throws IOException {
        Files.createDirectories(root);
        Path path=root.resolve(id+".html");
        Files.writeString(path,html);
    }

    public String read(String id) throws IOException {
        Path path=root.resolve(id+".html");
        return Files.readString(path);
    }

    public boolean exists(String id){
        Path path=root.resolve(id+".html");
        return Files.exists(path);
    }
}

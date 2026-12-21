package sspu.jyl.paperreader.controller;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import sspu.jyl.paperreader.service.library.ImportService;
import sspu.jyl.paperreader.service.library.ImportService.Request;

@RestController
@RequestMapping("/api")
public record ImportController(ImportService service) {
  @PostMapping("/upload")
  public long upload(@RequestAttribute long uid, @RequestParam MultipartFile file)
      throws IOException {
    return service.upload(uid, file.getOriginalFilename(), file.getBytes());
  }

  @GetMapping("/imports")
  public List<Map<String, Object>> history(@RequestAttribute long uid) {
    return service.history(uid);
  }

  @PostMapping("/import")
  public long bring(@RequestAttribute long uid, @RequestBody Request req) throws IOException {
    return service.bring(uid, req);
  }

  @PostMapping("/join/{paper}")
  public long join(@RequestAttribute long uid, @PathVariable long paper) {
    return service.join(uid, paper);
  }
}

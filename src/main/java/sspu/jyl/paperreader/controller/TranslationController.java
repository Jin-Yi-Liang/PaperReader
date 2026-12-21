package sspu.jyl.paperreader.controller;

import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.service.reading.TranslationService;
import sspu.jyl.paperreader.service.reading.TranslationService.Request;

@RestController
public record TranslationController(TranslationService service) {
  @PostMapping("/api/read/{id}/translate")
  public Map<String, Object> translate(
      @RequestAttribute long uid, @PathVariable long id, @RequestBody Request req)
      throws IOException {
    return service.translate(uid, id, req);
  }
}

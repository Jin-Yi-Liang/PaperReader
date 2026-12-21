package sspu.jyl.paperreader.controller;

import java.io.IOException;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.service.reading.VisualService;

@RestController
public record VisualController(VisualService service) {
  @GetMapping(value = "/api/read/{id}/image", produces = "image/png")
  public byte[] preview(
      @RequestAttribute long uid,
      @PathVariable long id,
      @RequestParam String fmt,
      @RequestParam String hash,
      @RequestParam int block,
      @RequestParam int index)
      throws IOException {
    return service.preview(uid, id, fmt, hash, block, index);
  }
}

package sspu.jyl.paperreader.controller;

import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.service.reading.ReadingService;
import sspu.jyl.paperreader.service.reading.ReadingService.Edit;
import sspu.jyl.paperreader.service.reading.ReadingService.Mark;
import sspu.jyl.paperreader.service.reading.ReadingService.Note;
import sspu.jyl.paperreader.service.reading.ReadingService.Position;

@RestController
@RequestMapping("/api/read/{id}")
public record ReadingController(ReadingService service) {
  @GetMapping(produces = "application/json")
  public Map<String, Object> open(
      @RequestAttribute long uid, @PathVariable long id, @RequestParam(required = false) String fmt)
      throws IOException {
    return service.open(uid, id, fmt);
  }

  @GetMapping("/formats")
  public Map<String, Object> formats(@RequestAttribute long uid, @PathVariable long id) {
    return service.formats(uid, id);
  }

  @GetMapping(value = "/pdf", produces = "application/pdf")
  public byte[] pdf(
      @RequestAttribute long uid,
      @PathVariable long id,
      @RequestParam(required = false) String hash)
      throws IOException {
    return service.pdf(uid, id, hash);
  }

  @PostMapping("/progress")
  public void progress(@RequestAttribute long uid, @PathVariable long id, @RequestBody Position p)
      throws IOException {
    service.progress(uid, id, p);
  }

  @PostMapping("/mark")
  public long mark(@RequestAttribute long uid, @PathVariable long id, @RequestBody Mark m)
      throws IOException {
    return service.mark(uid, id, m);
  }

  @PutMapping("/mark/{key}")
  public void edit(
      @RequestAttribute long uid,
      @PathVariable long id,
      @PathVariable long key,
      @RequestBody Edit edit) {
    service.edit(uid, id, key, edit);
  }

  @PostMapping("/note")
  public void note(@RequestAttribute long uid, @PathVariable long id, @RequestBody Note n) {
    service.note(uid, id, n);
  }

  @DeleteMapping("/{type}/{key}")
  public void delete(
      @RequestAttribute long uid,
      @PathVariable long id,
      @PathVariable String type,
      @PathVariable long key) {
    service.delete(uid, id, type, key);
  }
}

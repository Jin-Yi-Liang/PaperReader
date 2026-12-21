package sspu.jyl.paperreader.controller;

import java.util.Map;
import java.util.Set;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.service.library.LibraryService;
import sspu.jyl.paperreader.service.library.LibraryService.Category;

@RestController
@RequestMapping("/api")
public record LibraryController(LibraryService service) {
  @GetMapping("/library")
  public Map<String, Object> list(
      @RequestAttribute long uid,
      @RequestParam(defaultValue = "") String query,
      @RequestParam(defaultValue = "false") boolean discover,
      @RequestParam(name = "tag", required = false) Set<Long> tags) {
    return service.list(uid, query, discover, tags);
  }

  @PostMapping("/category")
  public void change(@RequestAttribute long uid, @RequestBody Category c) {
    service.change(uid, c);
  }

  @DeleteMapping("/items/{id}")
  public void remove(@RequestAttribute long uid, @PathVariable long id) {
    service.remove(uid, id);
  }
}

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
      @RequestParam(name = "tag", required = false) Set<Long> tags,
      @RequestParam(defaultValue = "false") boolean allTags) {
    return service.list(uid, query, discover, tags, allTags);
  }

  @PostMapping("/items/batch")
  public void batch(@RequestAttribute long uid, @RequestBody LibraryService.Batch request) {
    service.batch(uid, request);
  }

  @GetMapping("/items/trash")
  public Object trash(@RequestAttribute long uid) {
    return service.trash(uid);
  }

  @PostMapping("/items/trash")
  public void trash(@RequestAttribute long uid, @RequestBody LibraryService.TrashChange request) {
    service.trash(uid, request);
  }

  @GetMapping("/category/folders/{id}/impact")
  public Map<String, Object> impact(@RequestAttribute long uid, @PathVariable long id) {
    return service.folderImpact(uid, id);
  }

  @PostMapping("/category/folders/{id}/remove")
  public void removeFolder(@RequestAttribute long uid, @PathVariable long id,
      @RequestBody LibraryService.FolderRemoval request) {
    service.removeFolder(uid, id, request);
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

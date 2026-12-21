package sspu.jyl.paperreader.controller;

import java.util.Map;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.service.agent.ModelService;
import sspu.jyl.paperreader.service.agent.ModelService.Config;

@RestController
@RequestMapping("/api/models")
public record ModelController(ModelService service) {
  @GetMapping
  public Map<String, Object> list(@RequestAttribute long uid) {
    return service.list(uid);
  }

  @PostMapping
  public long add(@RequestAttribute long uid, @RequestBody Config c) {
    return service.add(uid, c);
  }

  @PostMapping("/{id}/default")
  public void select(@RequestAttribute long uid, @PathVariable long id) {
    service.select(uid, id);
  }

  @DeleteMapping("/{id}")
  public void delete(@RequestAttribute long uid, @PathVariable long id) {
    service.delete(uid, id);
  }
}

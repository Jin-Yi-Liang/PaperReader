package sspu.jyl.paperreader.controller;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.service.academic.ScholarshipService;
import sspu.jyl.paperreader.service.academic.ScholarshipService.Post;

@RestController
@RequestMapping("/api")
public record ScholarshipController(ScholarshipService service) {
  @GetMapping("/blog")
  public List<Map<String, Object>> blog() {
    return service.blog();
  }

  @GetMapping("/blog/{id}")
  public Map<String, Object> detail(@PathVariable long id) {
    return service.detail(id);
  }

  @PostMapping("/blog")
  public void publish(@RequestAttribute long uid, @RequestBody Post p) {
    service.publish(uid, p);
  }

  @GetMapping("/academic/{id}")
  public Map<String, Object> lookup(@RequestAttribute long uid, @PathVariable long id) {
    return service.lookup(uid, id);
  }
}

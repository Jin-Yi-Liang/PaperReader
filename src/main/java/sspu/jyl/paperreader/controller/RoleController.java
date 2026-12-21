package sspu.jyl.paperreader.controller;

import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.service.identity.RoleService;
import sspu.jyl.paperreader.service.identity.RoleService.Change;

@RestController
@RequestMapping("/api/admin/roles")
public record RoleController(RoleService service) {
  @PostMapping
  public void set(@RequestAttribute long uid, @RequestBody Change change) {
    service.set(uid, change);
  }
}

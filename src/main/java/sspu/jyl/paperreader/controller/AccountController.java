package sspu.jyl.paperreader.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.service.identity.AccountService;
import sspu.jyl.paperreader.service.identity.AccountService.Credentials;
import sspu.jyl.paperreader.service.identity.AccountService.Settings;

@RestController
@RequestMapping("/api")
public record AccountController(AccountService service) {
  @PostMapping({"/login", "/register"})
  public void enter(HttpServletRequest r, @RequestBody Credentials c) {
    long uid = service.authenticate(c, r.getRequestURI().equals("/api/register"));
    if (r.getSession(false) != null) r.getSession().invalidate();
    r.getSession().setAttribute("uid", uid);
  }

  @PostMapping("/logout")
  public void logout(HttpSession s) {
    s.invalidate();
  }

  @GetMapping("/me")
  public Map<String, Object> me(@RequestAttribute long uid) {
    return service.me(uid);
  }

  @PostMapping("/settings")
  public void settings(@RequestAttribute long uid, @RequestBody Settings s) {
    service.settings(uid, s);
  }
}

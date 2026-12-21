package sspu.jyl.paperreader.controller;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import sspu.jyl.paperreader.service.library.AdministrationService;
import sspu.jyl.paperreader.service.library.AdministrationService.Preview;

@RestController
@RequestMapping("/api/admin")
public record AdministrationController(AdministrationService service) {
  private static final String PREVIEW = "paperreader.delete.preview";

  @PostMapping("/{id}/preview")
  public Map<String, Object> preview(
      @RequestAttribute long uid, @PathVariable long id, HttpSession session) {
    Preview preview = service.preview(uid, id);
    session.setAttribute(PREVIEW, preview);
    return Map.of("token", preview.token(), "impact", preview.impact());
  }

  @PostMapping("/{id}")
  public void mutate(
      @RequestAttribute long uid,
      @PathVariable long id,
      @RequestParam String action,
      @RequestParam String reason,
      @RequestParam(defaultValue = "") String token,
      @RequestParam(defaultValue = "") String title,
      @RequestParam(required = false) MultipartFile file,
      HttpSession session)
      throws IOException {
    Preview prior = (Preview) session.getAttribute(PREVIEW);
    service.mutate(
        uid, id, action, reason, token, title, file == null ? null : file.getBytes(), prior);
    if ("DELETE".equals(action) && session.getAttribute(PREVIEW) == prior)
      session.removeAttribute(PREVIEW);
  }

  @GetMapping("/audit")
  public Map<String, Object> audit(@RequestAttribute long uid) {
    return service.audit(uid);
  }
}

package sspu.jyl.paperreader.controller;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.service.agent.ConversationService;
import sspu.jyl.paperreader.service.agent.ConversationService.Ask;

@RestController
@RequestMapping("/api")
public record ConversationController(ConversationService service) {
  @GetMapping("/chats")
  public List<Map<String, Object>> list(@RequestAttribute long uid) {
    return service.list(uid);
  }

  @GetMapping("/chats/{id}")
  public Map<String, Object> history(@RequestAttribute long uid, @PathVariable long id) {
    return service.history(uid, id);
  }

  @PatchMapping("/chats/{id}")
  public void preferences(
      @RequestAttribute long uid, @PathVariable long id,
      @RequestBody ConversationService.Preferences change) {
    service.preferences(uid, id, change);
  }

  @PostMapping("/ask")
  public long ask(@RequestAttribute long uid, @RequestBody Ask a) throws IOException {
    return service.ask(uid, a);
  }

  @PostMapping("/chats/{chat}/messages/{message}/{action}")
  public void controlReply(
      @RequestAttribute long uid,
      @PathVariable long chat,
      @PathVariable long message,
      @PathVariable String action) {
    service.controlReply(uid, chat, message, action);
  }

  @PostMapping("/tasks/{id}/{action}")
  public void control(
      @RequestAttribute long uid, @PathVariable long id, @PathVariable String action) {
    service.control(uid, id, action);
  }

  @GetMapping(value = "/files/{run}/{kind}", produces = "application/octet-stream")
  public byte[] file(@RequestAttribute long uid, @PathVariable long run, @PathVariable String kind)
      throws IOException {
    return service.file(uid, run, kind);
  }
}

package sspu.jyl.paperreader.controller;

import jakarta.servlet.http.HttpSession;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import sspu.jyl.paperreader.service.agent.ReplyStreamService;

@RestController
@RequestMapping("/api/chats")
public record ReplyStreamController(ReplyStreamService service) {
  @GetMapping(
      value = "/{chat}/messages/{message}/stream",
      produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter watch(
      @RequestAttribute long uid,
      @PathVariable long chat,
      @PathVariable long message,
      HttpSession session) {
    var emitter = new SseEmitter(300000L);
    var closed = new AtomicBoolean();
    emitter.onCompletion(() -> closed.set(true));
    emitter.onTimeout(() -> closed.set(true));
    emitter.onError(e -> closed.set(true));
    service.watch(
        uid,
        chat,
        message,
        new ReplyStreamService.Listener() {
          public boolean active() {
            return !closed.get() && Objects.equals(session.getAttribute("uid"), uid);
          }

          public void progress(ReplyStreamService.Update update) throws java.io.IOException {
            emitter.send(SseEmitter.event().name("progress").data(update));
          }

          public void settled() throws java.io.IOException {
            emitter.send(SseEmitter.event().name("settled").data("reload"));
          }

          public void close() {
            emitter.complete();
          }
        });
    return emitter;
  }
}

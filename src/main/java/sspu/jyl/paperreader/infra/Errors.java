package sspu.jyl.paperreader.infra;

import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class Errors {
  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<?> error(ResponseStatusException e) {
    return ResponseEntity.status(e.getStatusCode()).body(Map.of("error", e.getReason()));
  }

  @ExceptionHandler(DataIntegrityViolationException.class)
  ResponseEntity<?> conflict() {
    return ResponseEntity.status(409).body(Map.of("error", "名称重复、关联无效或仍有依赖"));
  }

  @ExceptionHandler(java.io.IOException.class)
  ResponseEntity<?> io() {
    return ResponseEntity.status(502).body(Map.of("error", "读取失败，请检查文件或稍后重试"));
  }
}

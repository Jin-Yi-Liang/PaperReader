package sspu.jyl.paperreader.controller;

import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.domain.*;

@RestControllerAdvice
public class Errors {
  @ExceptionHandler(InvalidInput.class)
  ResponseEntity<?> invalid(InvalidInput e) {
    return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
  }

  @ExceptionHandler(MissingRecord.class)
  ResponseEntity<?> missing(MissingRecord e) {
    return ResponseEntity.status(404).body(Map.of("error", e.getMessage()));
  }

  @ExceptionHandler(Forbidden.class)
  ResponseEntity<?> forbidden(Forbidden e) {
    return ResponseEntity.status(403).body(Map.of("error", e.getMessage()));
  }

  @ExceptionHandler(DataIntegrityViolationException.class)
  ResponseEntity<?> conflict() {
    return ResponseEntity.status(409).body(Map.of("error", "名称重复、关联无效或仍有依赖"));
  }

  @ExceptionHandler(java.io.IOException.class)
  ResponseEntity<?> io(HttpServletResponse response) {
    // Switching conversations can disconnect an SSE response after its headers were sent.
    if (response.isCommitted()) return null;
    return ResponseEntity.status(502).body(Map.of("error", "读取失败，请检查文件或稍后重试"));
  }
}

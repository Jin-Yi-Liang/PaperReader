package sspu.jyl.paperreader.controller;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import sspu.jyl.paperreader.service.identity.AccountService;

@Component
public class SessionGate extends OncePerRequestFilter {
  private static final Set<String> PUBLIC =
      Set.of(
          "/",
          "/index.html",
          "/app.js",
          "/app.css",
          "/catalog.js",
          "/reader.js",
          "/pdf.js",
          "/webjars/markdown-it/15.0.3/dist/browser/markdown-it.umd.min.js",
          "/math.js",
          "/conversation.js",
          "/arc.js",
          "/account.js",
          "/icons.js",
          "/brand.svg",
          "/api/login",
          "/api/register",
          "/error");
  private final AccountService accounts;

  public SessionGate(AccountService accounts) {
    this.accounts = accounts;
  }

  private static void reject(HttpServletResponse p, int code, String message) throws IOException {
    p.setStatus(code);
    p.setContentType("application/json;charset=UTF-8");
    p.getWriter().write("{\"error\":\"" + message + "\"}");
  }

  private static String policy(String path, String method) {
    if (path.startsWith("/webjars/pdfjs-dist/")) return "reader:manage";
    String[] parts = path.split("/");
    if (parts.length < 3) return null;
    return switch (parts[2]) {
      case "me", "logout", "settings" -> "settings:manage";
      case "library", "join", "academic" -> "paper:read";
      case "import", "imports" -> "paper:import";
      case "upload", "items", "category" -> "library:manage";
      case "read" -> "reader:manage";
      case "ask", "chats", "tasks", "files" -> "conversation:manage";
      case "models" -> "model:manage";
      case "blog" -> method.equals("GET") ? "blog:read" : "blog:publish";
      case "admin" ->
          path.startsWith("/api/admin/roles")
              ? "role:manage"
              : path.startsWith("/api/admin/audit") ? "audit:read" : "paper:update";
      default -> null;
    };
  }

  @Override
  protected void doFilterInternal(HttpServletRequest r, HttpServletResponse p, FilterChain chain)
      throws IOException, ServletException {
    String path = r.getRequestURI();
    boolean pdf = path.matches("/api/read/[0-9]+/pdf");
    p.setHeader("X-Content-Type-Options", "nosniff");
    p.setHeader(
        "Content-Security-Policy",
        "default-src 'self'; style-src 'self' 'unsafe-inline'; font-src 'self' blob: data:; img-src"
            + " 'self' blob: data: https://arxiv.org; object-src "
            + (pdf ? "'self'" : "'none'")
            + "; frame-ancestors "
            + (pdf ? "'self'" : "'none'")
            + "; base-uri 'none'; form-action 'self'");
    p.setHeader("Referrer-Policy", "no-referrer");
    if (path.startsWith("/api/")) p.setHeader("Cache-Control", "no-store");
    if (!r.getMethod().equals("GET") && !"1".equals(r.getHeader("X-Reader"))) {
      reject(p, 403, "请求来源未通过校验");
      return;
    }
    if (!PUBLIC.contains(path) && !path.startsWith("/webjars/katex/0.16.47/dist/")) {
      var session = r.getSession(false);
      Object principal = session == null ? null : session.getAttribute("uid");
      if (!(principal instanceof Long uid) || !accounts.enabled(uid)) {
        reject(p, 401, "登录已失效，请重新登录");
        return;
      }
      String permission = policy(path, r.getMethod());
      if (permission == null || !accounts.permitted(uid, permission)) {
        reject(p, 403, "未获授权");
        return;
      }
      r.setAttribute("uid", uid);
    }
    chain.doFilter(r, p);
  }
}

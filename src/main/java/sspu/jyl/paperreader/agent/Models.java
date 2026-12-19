package sspu.jyl.paperreader.agent;

import static sspu.jyl.paperreader.infra.Database.*;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.*;
import sspu.jyl.paperreader.infra.Database;

@RestController
@RequestMapping("/api/models")
public record Models(Database db, Environment env) {
  public record Choice(long id, String model, String endpoint, String key) {
    public String toString() {
      return model;
    }
  }

  public record Config(String model, String endpoint, String key, boolean primary) {
    public String toString() {
      return model;
    }
  }

  String crypt(long uid, String input, boolean encrypt) {
    try {
      var key =
          new SecretKeySpec(
              Base64.getDecoder().decode(env.getRequiredProperty("KEY_ENCRYPTION")), "AES");
      var cipher = Cipher.getInstance("AES/GCM/NoPadding");
      byte[] data =
          encrypt ? input.getBytes(StandardCharsets.UTF_8) : Base64.getDecoder().decode(input);
      byte[] nonce = new byte[12];
      if (encrypt) new SecureRandom().nextBytes(nonce);
      else System.arraycopy(data, 0, nonce, 0, 12);
      cipher.init(
          encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
          key,
          new GCMParameterSpec(128, nonce));
      cipher.updateAAD(Long.toString(uid).getBytes(StandardCharsets.UTF_8));
      if (!encrypt)
        return new String(cipher.doFinal(data, 12, data.length - 12), StandardCharsets.UTF_8);
      byte[] out = cipher.doFinal(data);
      return Base64.getEncoder()
          .encodeToString(
              java.nio.ByteBuffer.allocate(out.length + 12).put(nonce).put(out).array());
    } catch (Exception e) {
      throw new IllegalStateException("模型密钥配置不可用");
    }
  }

  String endpoint(String url) {
    require(
        Arrays.asList(env.getProperty("MODEL_ENDPOINTS", "").split(",")).contains(valid(url, 500)),
        "地址未获部署方授权");
    URI uri = URI.create(url);
    require(
        uri.getHost() != null
            && uri.getUserInfo() == null
            && uri.getQuery() == null
            && uri.getFragment() == null
            && Set.of("https", "http").contains(uri.getScheme()),
        "地址无效");
    return url;
  }

  public List<String> vision() {
    return Arrays.stream(env.getProperty("VISION_MODELS", "").split(","))
        .map(String::strip)
        .filter(s -> !s.isBlank())
        .toList();
  }

  @GetMapping
  public Object list(@RequestAttribute long uid) {
    return Map.of(
        "vision",
        vision(),
        "system",
        env.getProperty("MODEL_NAME", ""),
        "configs",
        db.rows("select id,model,provider,endpoint,is_default from model_config where uid=?", uid));
  }

  @PostMapping
  public long add(@RequestAttribute long uid, @RequestBody Config c) {
    return db.atomic(
        () -> {
          db.lock(uid);
          if (c.primary) clear(uid);
          return db.insert(
              "insert into model_config(uid,model,endpoint,secret,is_default) values(?,?,?,?,?)",
              uid,
              valid(c.model, 160),
              endpoint(c.endpoint),
              crypt(uid, valid(c.key, 4000), true),
              c.primary);
        });
  }

  void clear(long uid) {
    db.exec("update model_config set is_default=false where uid=?", uid);
  }

  @PostMapping("/{id}/default")
  public void select(@RequestAttribute long uid, @PathVariable long id) {
    db.atomic(
        () -> {
          db.lock(uid);
          clear(uid);
          if (id != 0)
            require(
                db.exec("update model_config set is_default=true where uid=? and id=?", uid, id)
                    == 1,
                "配置不存在");
          return null;
        });
  }

  @DeleteMapping("/{id}")
  public void delete(@RequestAttribute long uid, @PathVariable long id) {
    db.exec("delete from model_config where uid=? and id=?", uid, id);
  }

  public Choice choose(long uid, Long id) {
    if (id == null) {
      var rows = db.rows("select id from model_config where uid=? and is_default", uid);
      id = rows.isEmpty() ? 0L : num(rows.get(0), "id");
    }
    if (id == 0)
      return new Choice(
          0,
          valid(env.getProperty("MODEL_NAME"), 160),
          endpoint(env.getProperty("MODEL_BASE_URL")),
          env.getProperty("MODEL_API_KEY", ""));
    var c = db.one("select * from model_config where uid=? and id=?", uid, id);
    return new Choice(
        id,
        (String) c.get("model"),
        endpoint((String) c.get("endpoint")),
        crypt(uid, (String) c.get("secret"), false));
  }
}

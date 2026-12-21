package sspu.jyl.paperreader.service.agent;

import static sspu.jyl.paperreader.domain.Checks.*;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import sspu.jyl.paperreader.dao.AccountDao;
import sspu.jyl.paperreader.dao.ModelDao;
import sspu.jyl.paperreader.domain.ModelChoice;
import sspu.jyl.paperreader.service.Transactions;

@Service
public record ModelService(ModelDao dao, Transactions tx, AccountDao accountDao, Environment env) {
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

  public Map<String, Object> list(long uid) {
    return Map.of(
        "vision",
        vision(),
        "system",
        env.getProperty("MODEL_NAME", ""),
        "configs",
        dao.publicConfigs(uid));
  }

  public long add(long uid, Config c) {
    return tx.atomic(
        () -> {
          accountDao.lock(uid);
          if (c.primary) clear(uid);
          return dao.create(
              uid,
              valid(c.model, 160),
              endpoint(c.endpoint),
              crypt(uid, valid(c.key, 4000), true),
              c.primary);
        });
  }

  void clear(long uid) {
    dao.clearDefault(uid);
  }

  public void select(long uid, long id) {
    tx.atomic(
        () -> {
          accountDao.lock(uid);
          clear(uid);
          if (id != 0) require(dao.makeDefault(uid, id) == 1, "配置不存在");
          return null;
        });
  }

  public void delete(long uid, long id) {
    dao.delete(uid, id);
  }

  public ModelChoice choose(long uid, Long id) {
    if (id == null) {
      var rows = dao.defaultConfig(uid);
      id = rows.isEmpty() ? 0L : num(rows.get(0), "id");
    }
    if (id == 0)
      return new ModelChoice(
          0,
          valid(env.getProperty("MODEL_NAME"), 160),
          endpoint(env.getProperty("MODEL_BASE_URL")),
          env.getProperty("MODEL_API_KEY", ""));
    var c = dao.ownedConfig(uid, id);
    return new ModelChoice(
        id,
        (String) c.get("model"),
        endpoint((String) c.get("endpoint")),
        crypt(uid, (String) c.get("secret"), false));
  }
}

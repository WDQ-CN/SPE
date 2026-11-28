package com.spe.context.system.internal.security;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/** RFC 6238 TOTP（SHA1/6 位/30 秒，±1 窗口）与 Base32 密钥。 */
@Component
public class TotpService {

  private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
  private static final int STEP_SECONDS = 30;
  private static final int DIGITS = 6;

  public String generateSecret() {
    byte[] bytes = new byte[20];
    new SecureRandom().nextBytes(bytes);
    return base32Encode(bytes);
  }

  public String code(String secret, long epochSecond) {
    long counter = epochSecond / STEP_SECONDS;
    byte[] hash = hmac(secret, counter);
    int offset = hash[hash.length - 1] & 0x0f;
    int binary =
        ((hash[offset] & 0x7f) << 24)
            | ((hash[offset + 1] & 0xff) << 16)
            | ((hash[offset + 2] & 0xff) << 8)
            | (hash[offset + 3] & 0xff);
    int otp = binary % 1_000_000;
    return String.format("%06d", otp);
  }

  public boolean verify(String secret, String code) {
    if (secret == null || code == null || !code.matches("\\d{6}")) {
      return false;
    }
    try {
      long now = Instant.now().getEpochSecond();
      for (long delta = -1; delta <= 1; delta++) {
        String expected = code(secret, now + delta * STEP_SECONDS);
        if (MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.US_ASCII),
            code.getBytes(StandardCharsets.US_ASCII))) {
          return true;
        }
      }
      return false;
    } catch (RuntimeException ex) {
      // 密钥损坏（非 Base32）时按验证失败处理，不让登录返回 500。
      return false;
    }
  }

  public String otpauthUri(String username, String secret) {
    return "otpauth://totp/SPE:"
        + username
        + "?secret="
        + secret
        + "&issuer=SPE&algorithm=SHA1&digits="
        + DIGITS
        + "&period="
        + STEP_SECONDS;
  }

  private static byte[] hmac(String secret, long counter) {
    try {
      Mac mac = Mac.getInstance("HmacSHA1");
      mac.init(new SecretKeySpec(base32Decode(secret), "HmacSHA1"));
      return mac.doFinal(ByteBuffer.allocate(8).putLong(counter).array());
    } catch (Exception ex) {
      throw new IllegalStateException("TOTP 计算失败", ex);
    }
  }

  static String base32Encode(byte[] bytes) {
    StringBuilder out = new StringBuilder();
    int buffer = 0;
    int bits = 0;
    for (byte value : bytes) {
      buffer = (buffer << 8) | (value & 0xff);
      bits += 8;
      while (bits >= 5) {
        out.append(BASE32.charAt((buffer >> (bits - 5)) & 0x1f));
        bits -= 5;
      }
    }
    if (bits > 0) {
      out.append(BASE32.charAt((buffer << (5 - bits)) & 0x1f));
    }
    return out.toString();
  }

  static byte[] base32Decode(String text) {
    String normalized = text.replace("=", "").toUpperCase();
    int buffer = 0;
    int bits = 0;
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    for (char ch : normalized.toCharArray()) {
      int value = BASE32.indexOf(ch);
      if (value < 0) {
        throw new IllegalArgumentException("Base32 字符不合法");
      }
      buffer = (buffer << 5) | value;
      bits += 5;
      if (bits >= 8) {
        out.write((buffer >> (bits - 8)) & 0xff);
        bits -= 8;
      }
    }
    return out.toByteArray();
  }
}

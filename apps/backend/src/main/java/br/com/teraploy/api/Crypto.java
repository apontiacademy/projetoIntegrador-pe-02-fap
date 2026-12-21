package br.com.teraploy.api;

import org.apache.commons.codec.binary.Base32;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

@Component
final class Crypto {
    static final String TOKEN_PATTERN = "[A-Za-z0-9_-]{43}";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder URL64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base32 BASE32 = new Base32();
    private final byte[] signingKey;
    private final byte[] encryptionKey;
    final String origin;
    final boolean secure;

    Crypto(
            @Value("${teraploy.origin}") String origin,
            @Value("${teraploy.local-http}") boolean local,
            @Value("${teraploy.signing-key}") String signing,
            @Value("${teraploy.encryption-key}") String encryption) {
        URI uri = URI.create(origin);
        Set<String> loopback = Set.of("localhost", "127.0.0.1");
        boolean localOrigin =
                local
                        && "http".equals(uri.getScheme())
                        && uri.getHost() != null
                        && loopback.contains(uri.getHost());
        boolean httpsOrigin = !local && "https".equals(uri.getScheme());
        if ((!localOrigin && !httpsOrigin)
                || uri.getHost() == null
                || uri.getUserInfo() != null
                || !uri.getRawPath().isEmpty()
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null) {
            throw new IllegalArgumentException(
                    "APP_ORIGIN deve ser uma origem HTTPS ou loopback HTTP explícita.");
        }
        this.origin = origin;
        this.secure = !local;
        this.signingKey = key(signing);
        this.encryptionKey = key(encryption);
        if (MessageDigest.isEqual(signingKey, encryptionKey))
            throw new IllegalArgumentException("Use chaves distintas.");
    }

    private static byte[] key(String value) {
        if (!value.matches("[0-9a-fA-F]{64}"))
            throw new IllegalArgumentException("Configure chaves de 32 bytes em hexadecimal.");
        return HexFormat.of().parseHex(value);
    }

    static byte[] random(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    static String token() {
        return URL64.encodeToString(random(32));
    }

    static boolean tokenFormat(String value) {
        return value != null && value.matches(TOKEN_PATTERN);
    }

    static String digest(String value) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(bytes(value)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    String sign(String purpose, String value) {
        return URL64.encodeToString(hmac("HmacSHA256", signingKey, bytes(purpose + "\0" + value)));
    }

    static boolean same(String left, String right) {
        return right != null && MessageDigest.isEqual(bytes(left), bytes(right));
    }

    String encrypt(String aad, String plaintext) {
        byte[] iv = random(12);
        return "v1."
                + URL64.encodeToString(iv)
                + "."
                + URL64.encodeToString(aes(Cipher.ENCRYPT_MODE, aad, iv, bytes(plaintext)));
    }

    String decrypt(String aad, String ciphertext) {
        String[] fields = ciphertext.split("\\.", -1);
        if (fields.length != 3 || !"v1".equals(fields[0]))
            throw new IllegalArgumentException("Formato cifrado inválido.");
        var decoder = Base64.getUrlDecoder();
        return new String(
                aes(Cipher.DECRYPT_MODE, aad, decoder.decode(fields[1]), decoder.decode(fields[2])),
                StandardCharsets.UTF_8);
    }

    private byte[] aes(int mode, String aad, byte[] iv, byte[] input) {
        try {
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                    mode, new SecretKeySpec(encryptionKey, "AES"), new GCMParameterSpec(128, iv));
            cipher.updateAAD(bytes(aad));
            return cipher.doFinal(input);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Falha criptográfica.", e);
        }
    }

    static String seed() {
        return BASE32.encodeToString(random(20));
    }

    static String uri(String email, String seed) {
        return "otpauth://totp/Teraploy:"
                + URLEncoder.encode(email, StandardCharsets.UTF_8)
                + "?secret="
                + seed
                + "&issuer=Teraploy&algorithm=SHA1&digits=6&period=30";
    }

    static long checkTotp(String seed, String input, long lastStep, Instant now) {
        if (input == null || !input.matches("[0-9]{6}")) return -1;
        long step = now.getEpochSecond() / 30;
        for (long candidate = step - 1; candidate <= step + 1; candidate++) {
            if (candidate > lastStep && same(totp(seed, candidate), input)) return candidate;
        }
        return -1;
    }

    static String totp(String seed, long step) {
        byte[] mac =
                hmac(
                        "HmacSHA1",
                        BASE32.decode(seed),
                        ByteBuffer.allocate(Long.BYTES).putLong(step).array());
        int offset = mac[mac.length - 1] & 0x0f;
        int code = (ByteBuffer.wrap(mac, offset, 4).getInt() & 0x7fffffff) % 1_000_000;
        return String.format(Locale.ROOT, "%06d", code);
    }

    private static byte[] hmac(String algorithm, byte[] key, byte[] data) {
        try {
            var mac = Mac.getInstance(algorithm);
            mac.init(new SecretKeySpec(key, algorithm));
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}

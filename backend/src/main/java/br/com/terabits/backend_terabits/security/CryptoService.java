package br.com.terabits.backend_terabits.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;

@Service
public class CryptoService {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH = 12;
    private static final int GCM_TAG_LENGTH_BITS = 128;
    private static final int GCM_TAG_LENGTH_BYTES = 16;

    private final SecretKey masterKey;
    private final SecureRandom secureRandom = new SecureRandom();

    public CryptoService(@Value("${terabits.security.aes-master-key}") String hexKey) {
        byte[] keyBytes = HexFormat.of().parseHex(hexKey.trim());
        if (keyBytes.length != 32) {
            throw new IllegalArgumentException("AES_MASTER_KEY deve ter exatamente 32 bytes (64 caracteres hexadecimais).");
        }
        this.masterKey = new SecretKeySpec(keyBytes, "AES");
    }

    public record EncryptedPayload(String encryptedValue, String iv, String authTag) {}

    public EncryptedPayload encrypt(String plainText) {
        try {
            byte[] iv = new byte[GCM_IV_LENGTH];
            secureRandom.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv);
            cipher.init(Cipher.ENCRYPT_MODE, masterKey, spec);

            byte[] cipherTextWithTag = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
            int cipherTextLength = cipherTextWithTag.length - GCM_TAG_LENGTH_BYTES;

            byte[] cipherText = Arrays.copyOfRange(cipherTextWithTag, 0, cipherTextLength);
            byte[] authTag = Arrays.copyOfRange(cipherTextWithTag, cipherTextLength, cipherTextWithTag.length);

            return new EncryptedPayload(
                Base64.getEncoder().encodeToString(cipherText),
                Base64.getEncoder().encodeToString(iv),
                Base64.getEncoder().encodeToString(authTag)
            );
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao criptografar variável de ambiente.", e);
        }
    }

    public String decrypt(String encryptedValueBase64, String ivBase64, String authTagBase64) {
        try {
            byte[] cipherText = Base64.getDecoder().decode(encryptedValueBase64);
            byte[] iv = Base64.getDecoder().decode(ivBase64);
            byte[] authTag = Base64.getDecoder().decode(authTagBase64);

            byte[] combined = new byte[cipherText.length + authTag.length];
            System.arraycopy(cipherText, 0, combined, 0, cipherText.length);
            System.arraycopy(authTag, 0, combined, cipherText.length, authTag.length);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv);
            cipher.init(Cipher.DECRYPT_MODE, masterKey, spec);

            byte[] plainBytes = cipher.doFinal(combined);
            return new String(plainBytes, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao descriptografar variável de ambiente.", e);
        }
    }
}
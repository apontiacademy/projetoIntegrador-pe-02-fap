package br.com.terabits.backend_terabits.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CryptoServiceTest {

    // Chave hexadecimal de 64 caracteres (32 bytes = 256 bits) para teste
    private static final String TEST_MASTER_KEY =
        "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @Test
    void deveCriptografarEDescriptografarComSucesso() {
        CryptoService cryptoService = new CryptoService(TEST_MASTER_KEY);
        String segredoOriginal = "postgres://admin:senha_super_secreta@db:5432/prod";

        CryptoService.EncryptedPayload encrypted = cryptoService.encrypt(segredoOriginal);

        assertNotNull(encrypted.encryptedValue());
        assertNotNull(encrypted.iv());
        assertNotNull(encrypted.authTag());
        assertNotEquals(segredoOriginal, encrypted.encryptedValue());

        String descriptografado = cryptoService.decrypt(
            encrypted.encryptedValue(),
            encrypted.iv(),
            encrypted.authTag()
        );

        assertEquals(segredoOriginal, descriptografado);
    }

    @Test
    void deveGerarIvDiferenteParaMesmoValor() {
        CryptoService cryptoService = new CryptoService(TEST_MASTER_KEY);
        String valor = "mesmo-segredo";

        CryptoService.EncryptedPayload primeiro = cryptoService.encrypt(valor);
        CryptoService.EncryptedPayload segundo = cryptoService.encrypt(valor);

        assertNotEquals(primeiro.iv(), segundo.iv(), "Cada criptografia deve gerar um IV único");
        assertNotEquals(primeiro.encryptedValue(), segundo.encryptedValue());
    }

    @Test
    void deveFalharSeAuthTagForAdulterada() {
        CryptoService cryptoService = new CryptoService(TEST_MASTER_KEY);
        CryptoService.EncryptedPayload encrypted = cryptoService.encrypt("dado-sensivel");

        String tagAdulterada = "00000000000000000000000000000000";

        assertThrows(Exception.class, () ->
            cryptoService.decrypt(encrypted.encryptedValue(), encrypted.iv(), tagAdulterada)
        );
    }
}
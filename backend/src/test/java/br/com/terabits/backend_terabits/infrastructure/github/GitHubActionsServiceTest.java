package br.com.terabits.backend_terabits.infrastructure.github;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class GitHubActionsServiceTest {

    private static final String SECRET = "segredo-webhook-teste";

    @Test
    void deveValidarAssinaturaHmacCorreta() throws Exception {
        GitHubActionsService service = new GitHubActionsService("", SECRET);
        String payload = "{\"action\":\"completed\",\"workflow_run\":{\"id\":12345}}";

        String assinaturaValida = gerarAssinatura(payload, SECRET);

        assertTrue(service.isValidWebhookSignature(payload, assinaturaValida));
    }

    @Test
    void deveRejeitarAssinaturaInvalidaOuPayloadAdulterado() throws Exception {
        GitHubActionsService service = new GitHubActionsService("", SECRET);
        String payloadOriginal = "{\"action\":\"completed\",\"workflow_run\":{\"id\":12345}}";
        String assinatura = gerarAssinatura(payloadOriginal, SECRET);

        assertFalse(service.isValidWebhookSignature(payloadOriginal + " ", assinatura));
        assertFalse(service.isValidWebhookSignature(payloadOriginal, "sha256=0000000000000000"));
        assertFalse(service.isValidWebhookSignature(payloadOriginal, null));
    }

    private String gerarAssinatura(String payload, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] hash = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        return "sha256=" + HexFormat.of().formatHex(hash);
    }
}
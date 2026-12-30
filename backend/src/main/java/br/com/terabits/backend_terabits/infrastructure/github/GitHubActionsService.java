package br.com.terabits.backend_terabits.infrastructure.github;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;

@Service
public class GitHubActionsService {

    private static final Logger log = LoggerFactory.getLogger(GitHubActionsService.class);

    private final RestClient restClient;
    private final String webhookSecret;

    public GitHubActionsService(
        @Value("${terabits.github.webhook-secret}") String webhookSecret
    ) {
        this.webhookSecret = webhookSecret;
        this.restClient = RestClient.builder()
            .baseUrl("https://api.github.com")
            .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
            .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
            .build();
    }

    public void triggerWorkflowDispatch(
        String token,
        String repoOwner,
        String repoName,
        String workflowFile,
        String gitRef,
        Map<String, String> inputs
    ) {
        Map<String, Object> body = Map.of(
            "ref", gitRef,
            "inputs", inputs
        );

        // Um workflow recém-criado leva alguns segundos para o GitHub reconhecer.
        for (int attempt = 1; ; attempt++) {
            try {
                restClient.post()
                    .uri("/repos/{owner}/{repo}/actions/workflows/{workflow}/dispatches", repoOwner, repoName, workflowFile)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
                break;
            } catch (HttpClientErrorException.NotFound e) {
                if (attempt == 6) {
                    throw e;
                }
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }

        log.info("Workflow '{}' disparado em {}/{} na ref '{}'", workflowFile, repoOwner, repoName, gitRef);
    }

    public void cancelWorkflowRun(String token, String repoOwner, String repoName, long runId) {
        restClient.post()
            .uri("/repos/{owner}/{repo}/actions/runs/{runId}/cancel", repoOwner, repoName, runId)
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
            .retrieve()
            .toBodilessEntity();
        log.info("Cancelamento pedido para a execução {} em {}/{}", runId, repoOwner, repoName);
    }

    public boolean isValidWebhookSignature(String payload, String signatureHeader) {
        if (signatureHeader == null || !signatureHeader.startsWith("sha256=")) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec keySpec = new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(keySpec);
            byte[] expectedHash = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            String expectedSignature = "sha256=" + HexFormat.of().formatHex(expectedHash);

            return MessageDigest.isEqual(
                expectedSignature.getBytes(StandardCharsets.UTF_8),
                signatureHeader.getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception e) {
            return false;
        }
    }
}
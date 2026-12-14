package br.com.terabits.backend_terabits.infrastructure.github;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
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
    private final String githubToken;
    private final String webhookSecret;

    public GitHubActionsService(
        @Value("${terabits.github.token:}") String githubToken,
        @Value("${terabits.github.webhook-secret}") String webhookSecret
    ) {
        this.githubToken = githubToken;
        this.webhookSecret = webhookSecret;
        this.restClient = RestClient.builder()
            .baseUrl("https://api.github.com")
            .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
            .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
            .build();
    }

    public void triggerWorkflowDispatch(
        String repoOwner,
        String repoName,
        String workflowFile,
        String gitRef,
        Map<String, String> inputs
    ) {
        if (githubToken == null || githubToken.isBlank()) {
            log.warn("GITHUB_TOKEN não configurado; disparo real do workflow {}/{} ({}) ignorado em modo local.",
                repoOwner, repoName, workflowFile);
            return;
        }

        Map<String, Object> body = Map.of(
            "ref", gitRef,
            "inputs", inputs
        );

        restClient.post()
            .uri("/repos/{owner}/{repo}/actions/workflows/{workflow}/dispatches", repoOwner, repoName, workflowFile)
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + githubToken)
            .contentType(MediaType.APPLICATION_JSON)
            .body(body)
            .retrieve()
            .toBodilessEntity();

        log.info("Workflow '{}' disparado em {}/{} na ref '{}'", workflowFile, repoOwner, repoName, gitRef);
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
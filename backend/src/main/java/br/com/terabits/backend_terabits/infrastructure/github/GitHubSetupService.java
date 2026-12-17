package br.com.terabits.backend_terabits.infrastructure.github;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Prepara o repositório da aplicação: cria o workflow (se faltar) e o webhook. */
@Service
public class GitHubSetupService {

    private static final String WEBHOOK_PATH = "/api/webhooks/github";

    private final RestClient restClient;
    private final String webhookSecret;

    public GitHubSetupService(RestClient.Builder builder,
                              @Value("${terabits.github.webhook-secret}") String webhookSecret) {
        this.restClient = builder.baseUrl("https://api.github.com").build();
        this.webhookSecret = webhookSecret;
    }

    /** Nunca sobrescreve um workflow que já existe. branch nulo = branch padrão. */
    public void ensureWorkflow(String token, String owner, String repo, String file, String branch) {
        String path = "/repos/{owner}/{repo}/contents/.github/workflows/{file}";
        try {
            restClient.get()
                .uri(branch == null ? path : path + "?ref={ref}",
                    branch == null ? new Object[] {owner, repo, file} : new Object[] {owner, repo, file, branch})
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .toBodilessEntity();
        } catch (HttpClientErrorException.NotFound missing) {
            Map<String, String> body = new HashMap<>();
            body.put("message", "ci: adiciona o workflow de deploy do Terabits");
            body.put("content", Base64.getEncoder().encodeToString(template()));
            if (branch != null) {
                body.put("branch", branch);
            }
            restClient.put()
                .uri(path, owner, repo, file)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .body(body)
                .retrieve()
                .toBodilessEntity();
        }
    }

    /** Cria o webhook ou atualiza o anterior (a URL do túnel muda a cada execução). */
    public void ensureWebhook(String token, String owner, String repo, String publicUrl) {
        Map<String, Object> config = Map.of(
            "url", publicUrl + WEBHOOK_PATH,
            "content_type", "json",
            "secret", webhookSecret);

        JsonNode hooks = restClient.get()
            .uri("/repos/{owner}/{repo}/hooks?per_page=100", owner, repo)
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
            .retrieve()
            .body(JsonNode.class);

        Long existing = null;
        if (hooks != null) {
            for (JsonNode hook : hooks) {
                if (hook.path("config").path("url").asText().endsWith(WEBHOOK_PATH)) {
                    existing = hook.path("id").asLong();
                }
            }
        }

        Map<String, Object> body = Map.of("active", true, "events", List.of("workflow_run"), "config", config);
        var request = existing == null
            ? restClient.post().uri("/repos/{owner}/{repo}/hooks", owner, repo)
            : restClient.patch().uri("/repos/{owner}/{repo}/hooks/{id}", owner, repo, existing);
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
            .body(body)
            .retrieve()
            .toBodilessEntity();
    }

    private byte[] template() {
        try (var in = new ClassPathResource("templates/deployment.yml").getInputStream()) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("Modelo de workflow não encontrado.", e);
        }
    }
}

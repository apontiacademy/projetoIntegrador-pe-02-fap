package br.com.terabits.backend_terabits.api.controller;

import br.com.terabits.backend_terabits.infrastructure.github.GitHubActionsService;
import br.com.terabits.backend_terabits.service.DeploymentService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.Map;

@RestController
@RequestMapping("/api/webhooks")
public class GitHubWebhookController {

    private final GitHubActionsService gitHubActionsService;
    private final DeploymentService deploymentService;
    private final ObjectMapper objectMapper;

    public GitHubWebhookController(
        GitHubActionsService gitHubActionsService,
        DeploymentService deploymentService,
        ObjectMapper objectMapper
    ) {
        this.gitHubActionsService = gitHubActionsService;
        this.deploymentService = deploymentService;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/github")
    public ResponseEntity<?> handleGitHubWebhook(
        @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
        @RequestHeader(value = "X-GitHub-Event", required = false) String eventType,
        @RequestBody String rawPayload
    ) {
        if (!gitHubActionsService.isValidWebhookSignature(rawPayload, signature)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Assinatura HMAC do webhook inválida.");
        }

        if (!"workflow_run".equalsIgnoreCase(eventType)) {
            return ResponseEntity.ok(Map.of("ignored", true, "event", String.valueOf(eventType)));
        }

        try {
            JsonNode root = objectMapper.readTree(rawPayload);
            String action = root.path("action").asText();
            JsonNode workflowRun = root.path("workflow_run");
            long runId = workflowRun.path("id").asLong();
            String headBranch = workflowRun.path("head_branch").asText(null);
            String headSha = workflowRun.path("head_sha").asText(null);
            String conclusion = workflowRun.path("conclusion").asText(null);

            String created = workflowRun.path("created_at").asText(null);
            OffsetDateTime createdAt = created == null ? null : OffsetDateTime.parse(created);

            JsonNode repo = root.path("repository");
            String repoOwner = repo.path("owner").path("login").asText();
            String repoName = repo.path("name").asText();

            deploymentService.handleGitHubWorkflowEvent(
                action, runId, headBranch, headSha, conclusion, repoOwner, repoName,
                workflowRun.path("display_title").asText(null), createdAt
            );

            return ResponseEntity.ok(Map.of("processed", true));
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payload do webhook inválido: " + e.getMessage());
        }
    }
}
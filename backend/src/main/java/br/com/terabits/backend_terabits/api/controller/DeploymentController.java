package br.com.terabits.backend_terabits.api.controller;

import br.com.terabits.backend_terabits.service.DeploymentService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/applications/{appId}")
public class DeploymentController {

    private final DeploymentService deploymentService;

    public DeploymentController(DeploymentService deploymentService) {
        this.deploymentService = deploymentService;
    }

    public record TriggerDeployRequest(String gitRef) {}

    @PostMapping("/deployments")
    public ResponseEntity<?> triggerDeploy(
        @PathVariable UUID appId,
        @RequestBody(required = false) TriggerDeployRequest req,
        Authentication auth
    ) {
        UUID userId = (UUID) auth.getPrincipal();
        String gitRef = (req != null) ? req.gitRef() : null;
        return ResponseEntity.status(HttpStatus.ACCEPTED)
            .body(deploymentService.triggerDeploy(appId, userId, gitRef));
    }

    @GetMapping("/deployments")
    public ResponseEntity<?> listDeployments(@PathVariable UUID appId, Authentication auth) {
        return ResponseEntity.ok(deploymentService.listByApplication(appId, (UUID) auth.getPrincipal()));
    }

    @PostMapping("/deployments/{deploymentId}/rollback")
    public ResponseEntity<?> rollback(
        @PathVariable UUID appId,
        @PathVariable UUID deploymentId,
        Authentication auth
    ) {
        UUID userId = (UUID) auth.getPrincipal();
        return ResponseEntity.ok(deploymentService.rollback(appId, deploymentId, userId));
    }

    @GetMapping("/logs")
    public ResponseEntity<?> getLogs(
        @PathVariable UUID appId,
        @RequestParam(defaultValue = "100") int lines,
        Authentication auth
    ) {
        String logs = deploymentService.fetchLogs(appId, (UUID) auth.getPrincipal(), lines);
        return ResponseEntity.ok(Map.of("logs", logs));
    }
}
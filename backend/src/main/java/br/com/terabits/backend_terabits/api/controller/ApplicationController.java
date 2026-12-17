package br.com.terabits.backend_terabits.api.controller;

import br.com.terabits.backend_terabits.service.ApplicationService;
import br.com.terabits.backend_terabits.service.DeploymentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/applications")
public class ApplicationController {

    private final ApplicationService applicationService;

    private final DeploymentService deploymentService;

    public ApplicationController(ApplicationService applicationService, DeploymentService deploymentService) {
        this.deploymentService = deploymentService;
        this.applicationService = applicationService;
    }

    public record CreateAppRequest(
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Size(max = 60) String slug,
        @NotBlank @Size(max = 100) String repoOwner,
        @NotBlank @Size(max = 100) String repoName,
        @Size(max = 80) String branch,
        @Size(max = 100) String workflowFile,
        @NotNull @Min(1) @Max(65535) Integer internalPort
    ) {}

    public record UpsertEnvRequest(
        @NotBlank @Size(max = 255) String key,
        @NotNull String value
    ) {}

    public record UpdateAppRequest(
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Size(max = 80) String branch,
        @NotBlank @Size(max = 100) String workflowFile,
        @NotNull @Min(1) @Max(65535) Integer internalPort
    ) {}

    @PostMapping
    public ResponseEntity<?> create(@Valid @RequestBody CreateAppRequest req, Authentication auth) {
        UUID userId = (UUID) auth.getPrincipal();
        var created = applicationService.create(
            userId,
            req.name(),
            req.slug(),
            req.repoOwner(),
            req.repoName(),
            req.branch(),
            req.workflowFile(),
            req.internalPort()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    public ResponseEntity<?> list(Authentication auth) {
        return ResponseEntity.ok(applicationService.listOwned(userId(auth)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getById(@PathVariable UUID id, Authentication auth) {
        return ResponseEntity.ok(applicationService.getById(id, userId(auth)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable UUID id, @Valid @RequestBody UpdateAppRequest req, Authentication auth) {
        return ResponseEntity.ok(applicationService.update(
            id, userId(auth), req.name(), req.branch(), req.workflowFile(), req.internalPort()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable UUID id, Authentication auth) {
        deploymentService.deleteApplication(id, userId(auth));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/env")
    public ResponseEntity<?> listEnv(@PathVariable UUID id, Authentication auth) {
        return ResponseEntity.ok(applicationService.listEnvKeys(id, userId(auth)));
    }

    @PutMapping("/{id}/env")
    public ResponseEntity<?> upsertEnv(@PathVariable UUID id, @Valid @RequestBody UpsertEnvRequest req, Authentication auth) {
        return ResponseEntity.ok(applicationService.upsertEnvVariable(id, userId(auth), req.key(), req.value()));
    }

    @DeleteMapping("/{id}/env/{key}")
    public ResponseEntity<?> deleteEnv(@PathVariable UUID id, @PathVariable String key, Authentication auth) {
        applicationService.deleteEnvVariable(id, userId(auth), key);
        return ResponseEntity.noContent().build();
    }

    private UUID userId(Authentication auth) {
        return (UUID) auth.getPrincipal();
    }
}

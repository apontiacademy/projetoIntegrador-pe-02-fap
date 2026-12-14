package br.com.terabits.backend_terabits.api.controller;

import br.com.terabits.backend_terabits.service.ApplicationService;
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

    public ApplicationController(ApplicationService applicationService) {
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
    public ResponseEntity<?> listAll() {
        return ResponseEntity.ok(applicationService.listAll());
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getById(@PathVariable UUID id) {
        return ResponseEntity.ok(applicationService.getById(id));
    }

    @GetMapping("/{id}/env")
    public ResponseEntity<?> listEnv(@PathVariable UUID id) {
        return ResponseEntity.ok(applicationService.listEnvKeys(id));
    }

    @PutMapping("/{id}/env")
    public ResponseEntity<?> upsertEnv(@PathVariable UUID id, @Valid @RequestBody UpsertEnvRequest req) {
        return ResponseEntity.ok(applicationService.upsertEnvVariable(id, req.key(), req.value()));
    }

    @DeleteMapping("/{id}/env/{key}")
    public ResponseEntity<?> deleteEnv(@PathVariable UUID id, @PathVariable String key) {
        applicationService.deleteEnvVariable(id, key);
        return ResponseEntity.noContent().build();
    }
}
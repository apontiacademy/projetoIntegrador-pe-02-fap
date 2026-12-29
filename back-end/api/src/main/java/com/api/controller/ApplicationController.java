package com.api.controller;


import com.api.dto.request.CreateApplicationRequest;
import com.api.dto.request.UpdateApplicationRequest;
import com.api.dto.response.ApplicationResponse;
import com.api.exception.ApiError;
import com.api.service.ApplicationService;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/applications")
@Tag(name = "Applications", description = "CRUD de aplicações e configuração de repositórios.")
@SecurityRequirement(name = "BearerAuth")
public class ApplicationController {

    private final ApplicationService applicationService;

    public ApplicationController(ApplicationService applicationService) {
        this.applicationService = applicationService;
    }

    @GetMapping
    @Operation(summary = "Listar aplicações", description = "Lista somente as aplicações pertencentes ao usuário autenticado.")
    @ApiResponse(responseCode = "200", description = "Aplicações encontradas.")
    @ApiResponse(responseCode = "401", description = "JWT ausente ou inválido.")
    public ResponseEntity<List<ApplicationResponse>> listApplications(Authentication authentication) {
        Long userId = extractUserId(authentication);
        return ResponseEntity.ok(applicationService.listByOwner(userId));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Obter aplicação", description = "Retorna os detalhes de uma aplicação do usuário autenticado.")
    @ApiResponse(responseCode = "200", description = "Aplicação encontrada.")
    @ApiResponse(responseCode = "404", description = "Aplicação inexistente ou sem acesso.")
    public ResponseEntity<ApplicationResponse> getApplication(
            Authentication authentication,
            @Parameter(description = "Identificador da aplicação.", example = "1")
            @PathVariable Long id
    ) {
        Long userId = extractUserId(authentication);
        return ResponseEntity.ok(applicationService.getById(userId, id));
    }

    @PostMapping
    @Operation(summary = "Criar aplicação", description = "Registra uma aplicação vinculada ao repositório GitHub e ao usuário autenticado.")
    @ApiResponse(responseCode = "201", description = "Aplicação criada.")
    @ApiResponse(responseCode = "400", description = "Campos inválidos.", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "409", description = "Conflito de nome, slug ou porta.")
    public ResponseEntity<ApplicationResponse> createApplication(
            Authentication authentication,
            @Valid @RequestBody CreateApplicationRequest request
    ) {
        Long userId = extractUserId(authentication);
        ApplicationResponse created = applicationService.createApplication(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Atualizar aplicação", description = "Atualiza as configurações editáveis de uma aplicação.")
    @ApiResponse(responseCode = "200", description = "Aplicação atualizada.")
    @ApiResponse(responseCode = "400", description = "Campos inválidos.", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "404", description = "Aplicação inexistente ou sem acesso.")
    public ResponseEntity<ApplicationResponse> updateApplication(
            Authentication authentication,
            @Parameter(description = "Identificador da aplicação.", example = "1")
            @PathVariable Long id,
            @Valid @RequestBody UpdateApplicationRequest request
    ) {
        Long userId = extractUserId(authentication);
        return ResponseEntity.ok(applicationService.updateApplication(userId, id, request));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Excluir aplicação", description = "Remove a aplicação e seus recursos remotos.")
    @ApiResponse(responseCode = "204", description = "Aplicação removida.")
    @ApiResponse(responseCode = "404", description = "Aplicação inexistente ou sem acesso.")
    public ResponseEntity<Void> deleteApplication(
            Authentication authentication,
            @Parameter(description = "Identificador da aplicação.", example = "1")
            @PathVariable Long id
    ) {
        Long userId = extractUserId(authentication);
        applicationService.deleteApplication(userId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/stop")
    @Operation(summary = "Parar aplicação", description = "Para o container da aplicação sem excluir sua configuração.")
    @ApiResponse(responseCode = "200", description = "Aplicação parada.")
    @ApiResponse(responseCode = "409", description = "Existe um deploy em andamento.")
    @ApiResponse(responseCode = "404", description = "Aplicação inexistente ou sem acesso.")
    public ResponseEntity<ApplicationResponse> stopApplication(
            Authentication authentication,
            @Parameter(description = "Identificador da aplicação.", example = "1")
            @PathVariable Long id
    ) {
        Long userId = extractUserId(authentication);
        return ResponseEntity.ok(applicationService.stopApplication(userId, id));
    }

    private Long extractUserId(Authentication authentication) {
        if (authentication == null || authentication.getPrincipal() == null) {
            throw new IllegalStateException("Missing authenticated principal");
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof Long id) {
            return id;
        }
        if (principal instanceof Number number) {
            return number.longValue();
        }
        return Long.valueOf(principal.toString());
    }
}

package com.api.controller;

import com.api.dto.response.DeploymentAcceptedResponse;
import com.api.dto.response.DeploymentResponse;
import com.api.dto.response.DeploymentLogsResponse;
import com.api.exception.ApiError;

import com.api.service.DeploymentService;
import com.api.service.DeploymentDispatchService;
import com.api.service.DeploymentAsyncService;
import com.api.service.DeploymentRollbackService;
import com.api.service.DeploymentLogsService;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

import java.util.List;

@RestController
@RequestMapping("/api")
@Tag(name = "Deployments", description = "Execução, histórico, acompanhamento, rollback e logs de deploy.")
@SecurityRequirement(name = "BearerAuth")
public class DeploymentController {

    private final DeploymentService deploymentService;
    private final DeploymentDispatchService dispatchService;
    private final DeploymentAsyncService asyncService;
    private final DeploymentRollbackService rollbackService;
    private final DeploymentLogsService logsService;

    public DeploymentController(
            DeploymentService deploymentService,
            DeploymentDispatchService dispatchService,
            DeploymentAsyncService asyncService,
            DeploymentRollbackService rollbackService,
            DeploymentLogsService logsService
    ) {

        this.deploymentService = deploymentService;
        this.dispatchService = dispatchService;
        this.asyncService = asyncService;
        this.rollbackService = rollbackService;
        this.logsService = logsService;
    }

    // Start deployment

    @PostMapping("/applications/{applicationId}/deploy")
    @Operation(summary = "Iniciar deploy", description = "Cria o registro do deploy, dispara o workflow GitHub Actions e devolve HTTP 202 para acompanhamento assíncrono.")
    @ApiResponse(responseCode = "202", description = "Deploy aceito para processamento.")
    @ApiResponse(responseCode = "404", description = "Aplicação inexistente ou sem acesso.")
    @ApiResponse(responseCode = "409", description = "Já existe um deploy em andamento para a aplicação.", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "502", description = "Falha ao comunicar com o GitHub.")
    public ResponseEntity<DeploymentAcceptedResponse> deploy(
            Authentication authentication,
            @Parameter(description = "Identificador da aplicação.", example = "1")
            @PathVariable Long applicationId
    ) {

        Long userId = extractUserId(authentication);

        DeploymentAcceptedResponse response =
                dispatchService.deploy(
                        userId,
                        applicationId
                );

        asyncService.monitor(
                userId,
                response.id()
        );

        return ResponseEntity
                .status(HttpStatus.ACCEPTED)
                .body(response);
    }

    // List deployment history

    @GetMapping("/applications/{applicationId}/deployments")
    @Operation(summary = "Listar deploys", description = "Lista o histórico de deploys de uma aplicação.")
    @ApiResponse(responseCode = "200", description = "Histórico de deploys.")
    @ApiResponse(responseCode = "404", description = "Aplicação inexistente ou sem acesso.")
    public ResponseEntity<List<DeploymentResponse>> listDeployments(
            Authentication authentication,
            @Parameter(description = "Identificador da aplicação.", example = "1")
            @PathVariable Long applicationId
    ) {

        Long userId = extractUserId(authentication);

        return ResponseEntity.ok(
                deploymentService.listDeployments(
                        userId,
                        applicationId
                )
        );
    }

    // Get deployment details

    @GetMapping("/deployments/{deploymentId}")
    @Operation(summary = "Consultar deploy", description = "Retorna os detalhes e o estado atual de um deploy.")
    @ApiResponse(responseCode = "200", description = "Deploy encontrado.")
    @ApiResponse(responseCode = "404", description = "Deploy inexistente ou sem acesso.")
    public ResponseEntity<DeploymentResponse> getDeployment(
            Authentication authentication,
            @Parameter(description = "Identificador do deploy.", example = "12")
            @PathVariable Long deploymentId
    ) {

        Long userId = extractUserId(authentication);

        return ResponseEntity.ok(
                deploymentService.getDeployment(
                        userId,
                        deploymentId
                )
        );
    }

    // Rollback deployment

    @PostMapping("/deployments/{deploymentId}/rollback")
    @Operation(summary = "Reverter deploy", description = "Cria um deploy de rollback usando uma versão anterior e executa a operação de forma assíncrona.")
    @ApiResponse(responseCode = "202", description = "Rollback aceito para processamento.")
    @ApiResponse(responseCode = "404", description = "Deploy inexistente ou sem acesso.")
    @ApiResponse(responseCode = "409", description = "Rollback incompatível com o estado atual.")
    public ResponseEntity<DeploymentAcceptedResponse> rollback(
            Authentication authentication,
            @Parameter(description = "Identificador do deploy de referência para buscar uma versão anterior.", example = "12")
            @PathVariable Long deploymentId
    ) {

        Long userId = extractUserId(authentication);

        DeploymentAcceptedResponse response =
                rollbackService.rollback(
                        userId,
                        deploymentId
                );

        // Execute the newly registered rollback asynchronously.

        asyncService.executeRollback(
                userId,
                response.id()
        );

        return ResponseEntity
                .status(HttpStatus.ACCEPTED)
                .body(response);
    }

    // Restore the exact successful deployment selected by the user.

    @PostMapping("/deployments/{deploymentId}/restore")
    @Operation(summary = "Restaurar versão selecionada", description = "Reutiliza a imagem de um deploy bem-sucedido selecionado, inclusive de uma aplicação parada, com execução assíncrona.")
    @ApiResponse(responseCode = "202", description = "Restauração aceita para processamento.")
    @ApiResponse(responseCode = "401", description = "Autenticação necessária.")
    @ApiResponse(responseCode = "403", description = "Deploy pertence a outro usuário.")
    @ApiResponse(responseCode = "404", description = "Deploy ou aplicação inexistente.")
    @ApiResponse(responseCode = "409", description = "Versão incompatível ou deploy em andamento.")
    public ResponseEntity<DeploymentAcceptedResponse> restore(
            Authentication authentication,
            @Parameter(description = "Identificador do deploy bem-sucedido selecionado.", example = "12")
            @PathVariable Long deploymentId
    ) {

        Long userId = extractUserId(authentication);

        DeploymentAcceptedResponse response =
                rollbackService.restore(userId, deploymentId);

        asyncService.executeRollback(userId, response.id());

        return ResponseEntity
                .status(HttpStatus.ACCEPTED)
                .body(response);
    }

    // Retrieve application logs

    @GetMapping("/applications/{applicationId}/logs")
    @Operation(summary = "Consultar logs", description = "Obtém as últimas linhas de log do container associado à aplicação.")
    @ApiResponse(responseCode = "200", description = "Logs retornados.")
    @ApiResponse(responseCode = "400", description = "Número de linhas inválido.", content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "404", description = "Aplicação inexistente ou sem acesso.")
    @ApiResponse(responseCode = "502", description = "Falha ao consultar o servidor de execução.")
    public ResponseEntity<DeploymentLogsResponse> getLogs(
            Authentication authentication,
            @Parameter(description = "Identificador da aplicação.", example = "1")
            @PathVariable Long applicationId,
            @Parameter(description = "Quantidade máxima de linhas de log a retornar.", example = "100")
            @RequestParam(defaultValue = "100") int lines
    ) {

        Long userId = extractUserId(authentication);

        return ResponseEntity.ok(
                logsService.getLogs(
                        userId,
                        applicationId,
                        lines
                )
        );
    }

    // Extract authenticated user ID

    private Long extractUserId(
            Authentication authentication
    ) {

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication.getPrincipal() == null) {

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Authentication required."
            );
        }

        Object principal =
                authentication.getPrincipal();

        if (principal instanceof Long id) {

            return id;
        }

        if (principal instanceof Number number) {

            return number.longValue();
        }

        try {

            return Long.valueOf(
                    principal.toString()
            );

        } catch (NumberFormatException exception) {

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Invalid authenticated principal."
            );
        }
    }
}
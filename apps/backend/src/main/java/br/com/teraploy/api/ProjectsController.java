package br.com.teraploy.api;

import static br.com.teraploy.api.Api.*;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;

@Tag(name = "Projetos", description = "Gestão de projetos, variáveis de ambiente, deploys, rollback, operações e logs.")
@RestController
@RequestMapping(Api.PREFIX + "/projects")
class ProjectsController {
    @Schema(name = "ProjectEnv", description = "Par chave/valor de variável de ambiente do projeto.")
    record Env(
            @Schema(description = "Nome da variável de ambiente.", example = "SPRING_PROFILES_ACTIVE")
                    @NotNull @Pattern(regexp = ProjectsService.ENV_KEY) String key,
            @Schema(description = "Valor da variável (armazenado cifrado).")
                    @NotNull @Size(max = 8192) String value) {}

    @Schema(name = "ProjectEnvValue", description = "Valor de uma variável de ambiente.")
    record Value(
            @Schema(description = "Valor da variável de ambiente.")
                    @NotNull @Size(max = 8192) String value) {}

    @Schema(name = "ProjectCreate", description = "Dados para criação de um novo projeto.")
    record Create(
            @Schema(description = "UUID da equipe proprietária do projeto.", format = "uuid")
                    @NotBlank String teamId,
            @Schema(description = "ID numérico do repositório GitHub aprovado.", example = "123456789")
                    @NotNull @Positive Integer repositoryId,
            @Schema(description = "Nome amigável do projeto.", example = "portal-clientes")
                    @NotBlank @Size(max = 100) String name,
            @Schema(description = "Branch autorizada para publicação.", example = "main")
                    @NotBlank String branch,
            @Schema(description = "Arquivo de workflow do GitHub Actions.", example = "deploy.yml")
                    @NotNull @Pattern(regexp = ProjectsService.WORKFLOW) String workflowFile,
            @Schema(description = "Porta interna exposta pelo contêiner.", example = "8080")
                    @NotNull @Min(1) @Max(65535) Integer internalPort,
            @Schema(description = "Caminho de verificação de saúde HTTP.", example = "/health")
                    @NotNull @Size(max = 128) @Pattern(regexp = ProjectsService.HEALTH) String healthPath,
            @Schema(description = "Lista opcional de variáveis de ambiente iniciais.")
                    @Size(max = 40) List<@NotNull @Valid Env> initialEnv) {}

    @Schema(name = "ProjectPatch", description = "Campos atualizáveis de configuração de um projeto.")
    record Patch(
            @Schema(description = "Novo nome do projeto.", example = "portal-clientes-v2")
                    @Size(max = 100) String name,
            @Schema(description = "Nova branch autorizada.", example = "release")
                    String branch,
            @Schema(description = "Nova porta interna do contêiner.", example = "8080")
                    @Min(1) @Max(65535) Integer internalPort,
            @Schema(description = "Novo caminho de verificação de saúde.", example = "/actuator/health")
                    @Size(max = 128) @Pattern(regexp = ProjectsService.HEALTH) String healthPath) {}

    @Schema(name = "EmptyBody", description = "Corpo vazio opcional.")
    record Empty() {}

    private final ProjectsService projects;
    private final SecuritySupport security;

    ProjectsController(ProjectsService projects, SecuritySupport security) {
        this.projects = projects;
        this.security = security;
    }

    @Operation(summary = "Listar projetos", description = "Lista projetos acessíveis ao usuário com filtros opcionais e paginação por cursor.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Lista paginada de projetos."),
        @ApiResponse(responseCode = "401", description = "Sessão inválida ou expirada.")
    })
    @GetMapping
    Object list(
            HttpServletRequest req,
            @RequestParam(required = false) String teamId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) ProjectsService.Status status,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return projects.list(
                req, teamId == null ? null : id(teamId), q, status, Cursor.of(cursor, limit));
    }

    @Operation(summary = "Criar projeto", description = "Cria um novo projeto vinculado a um repositório aprovado e reserva porta externa. Requer cabeçalho Idempotency-Key.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Projeto criado com ETag de revisão."),
        @ApiResponse(responseCode = "400", description = "Dados inválidos."),
        @ApiResponse(responseCode = "403", description = "Sem permissão para criar projetos na equipe."),
        @ApiResponse(responseCode = "409", description = "Conflito de dados ou idempotência.")
    })
    @PostMapping
    ResponseEntity<?> create(HttpServletRequest req, @RequestBody @Valid Create input) {
        var result = projects.create(req, input);
        return ResponseEntity.created(URI.create(PREFIX + "/projects/" + result.id()))
                .eTag(ProjectsService.etag(result.configRevision()))
                .body(result);
    }

    @Operation(summary = "Detalhar projeto", description = "Retorna os detalhes do projeto e o cabeçalho ETag correspondente à revisão atual.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Detalhes do projeto."),
        @ApiResponse(responseCode = "404", description = "Projeto não encontrado.")
    })
    @GetMapping("/{project}")
    ResponseEntity<?> details(HttpServletRequest req, @PathVariable String project) {
        var row = projects.details(req, id(project));
        return ResponseEntity.ok()
                .eTag(ProjectsService.etag(Db.num(row, "configRevision")))
                .body(row);
    }

    @Operation(summary = "Atualizar projeto", description = "Atualiza configurações do projeto. Exige cabeçalho If-Match com a revisão atual.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Projeto atualizado."),
        @ApiResponse(responseCode = "400", description = "Dados inválidos."),
        @ApiResponse(responseCode = "403", description = "Sem permissão."),
        @ApiResponse(responseCode = "412", description = "Revisão desatualizada (If-Match).")
    })
    @PatchMapping("/{project}")
    ResponseEntity<?> patch(
            HttpServletRequest req, @PathVariable String project, @RequestBody @Valid Patch input) {
        var row = projects.patch(req, id(project), input);
        return ResponseEntity.ok()
                .eTag(ProjectsService.etag(Db.num(row, "configRevision")))
                .body(row);
    }

    @Operation(summary = "Listar variáveis de ambiente", description = "Lista os metadados das variáveis de ambiente do projeto sem expor valores sensíveis.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Lista de variáveis com ETag."),
        @ApiResponse(responseCode = "403", description = "Sem permissão."),
        @ApiResponse(responseCode = "404", description = "Projeto não encontrado.")
    })
    @GetMapping("/{project}/env")
    ResponseEntity<?> env(HttpServletRequest req, @PathVariable String project) {
        var result = projects.env(req, id(project));
        return ResponseEntity.ok()
                .eTag(ProjectsService.etag(result.revision()))
                .body(new Page<>(result.items(), null));
    }

    @Operation(summary = "Definir variável de ambiente", description = "Cria ou atualiza o valor cifrado de uma variável de ambiente. Exige If-Match.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Variável salva."),
        @ApiResponse(responseCode = "409", description = "Existe uma operação ativa para o projeto."),
        @ApiResponse(responseCode = "412", description = "Revisão desatualizada (If-Match).")
    })
    @PutMapping("/{project}/env/{key}")
    ResponseEntity<?> setEnv(
            HttpServletRequest req,
            @PathVariable String project,
            @PathVariable String key,
            @RequestBody @Valid Value input) {
        return ResponseEntity.noContent()
                .eTag(
                        ProjectsService.etag(
                                projects.changeEnv(req, id(project), key, input.value())))
                .build();
    }

    @Operation(summary = "Remover variável de ambiente", description = "Remove uma variável de ambiente do projeto. Exige If-Match.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Variável removida."),
        @ApiResponse(responseCode = "409", description = "Existe uma operação ativa para o projeto."),
        @ApiResponse(responseCode = "412", description = "Revisão desatualizada (If-Match).")
    })
    @DeleteMapping("/{project}/env/{key}")
    ResponseEntity<?> removeEnv(
            HttpServletRequest req, @PathVariable String project, @PathVariable String key) {
        return ResponseEntity.noContent()
                .eTag(ProjectsService.etag(projects.changeEnv(req, id(project), key, null)))
                .build();
    }

    @Operation(summary = "Enfileirar deploy", description = "Solicita uma nova publicação assíncrona do projeto. Requer cabeçalho Idempotency-Key.")
    @ApiResponses({
        @ApiResponse(responseCode = "202", description = "Deploy enfileirado; retorna id, status e statusUrl."),
        @ApiResponse(responseCode = "403", description = "Sem permissão para publicar."),
        @ApiResponse(responseCode = "409", description = "Já existe operação em andamento.")
    })
    @PostMapping("/{project}/deployments")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Object deploy(
            HttpServletRequest req,
            @PathVariable String project,
            @RequestBody(required = false) Empty input) {
        return enqueue(req, project, ProjectsService.Type.DEPLOY, null);
    }

    @Operation(summary = "Listar histórico de deploys", description = "Retorna o histórico paginado de deployments do projeto.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Histórico de deployments."),
        @ApiResponse(responseCode = "404", description = "Projeto não encontrado.")
    })
    @GetMapping("/{project}/deployments")
    Object deployments(
            HttpServletRequest req,
            @PathVariable String project,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return projects.history(req, id(project), Cursor.of(cursor, limit));
    }

    @Operation(summary = "Consultar deploy específico", description = "Retorna detalhes e estado de um deployment do projeto.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Detalhes do deployment."),
        @ApiResponse(responseCode = "404", description = "Projeto ou deployment não encontrado.")
    })
    @GetMapping("/{project}/deployments/{deployment}")
    Object deployment(
            HttpServletRequest req, @PathVariable String project, @PathVariable String deployment) {
        return projects.operation(req, id(project), id(deployment), true);
    }

    @Operation(summary = "Enfileirar rollback", description = "Solicita restauração assíncrona para um deployment anterior. Requer If-Match e Idempotency-Key.")
    @ApiResponses({
        @ApiResponse(responseCode = "202", description = "Rollback enfileirado."),
        @ApiResponse(responseCode = "403", description = "Sem permissão."),
        @ApiResponse(responseCode = "409", description = "Operação já em andamento."),
        @ApiResponse(responseCode = "412", description = "Revisão desatualizada.")
    })
    @PostMapping("/{project}/deployments/{deployment}/rollback")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Object rollback(
            HttpServletRequest req,
            @PathVariable String project,
            @PathVariable String deployment,
            @RequestBody(required = false) Empty input) {
        return enqueue(req, project, ProjectsService.Type.ROLLBACK, id(deployment));
    }

    @Operation(summary = "Enfileirar exclusão de projeto", description = "Solicita a remoção assíncrona do contêiner e exclusão do projeto. Requer If-Match e Idempotency-Key.")
    @ApiResponses({
        @ApiResponse(responseCode = "202", description = "Exclusão enfileirada."),
        @ApiResponse(responseCode = "403", description = "Sem permissão."),
        @ApiResponse(responseCode = "409", description = "Operação já em andamento."),
        @ApiResponse(responseCode = "412", description = "Revisão desatualizada.")
    })
    @DeleteMapping("/{project}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Object delete(HttpServletRequest req, @PathVariable String project) {
        return enqueue(req, project, ProjectsService.Type.DELETE, null);
    }

    private Object enqueue(
            HttpServletRequest req, String project, ProjectsService.Type type, String source) {
        security.rate("operations:" + req.getRemoteAddr(), 60);
        return projects.enqueue(req, id(project), type, source);
    }

    @Operation(summary = "Consultar status de operação", description = "Consulta o estado atual de uma operação assíncrona (DEPLOY, ROLLBACK ou DELETE).")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Estado da operação."),
        @ApiResponse(responseCode = "404", description = "Operação não encontrada.")
    })
    @GetMapping("/{project}/operations/{operation}")
    Object operation(
            HttpServletRequest req, @PathVariable String project, @PathVariable String operation) {
        return projects.operation(req, id(project), id(operation), false);
    }

    @Operation(summary = "Consultar logs do projeto", description = "Retorna as últimas linhas de log do contêiner ativo (tail: 100, 200 ou 500).")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Logs retornados."),
        @ApiResponse(responseCode = "403", description = "Sem permissão logs.read."),
        @ApiResponse(responseCode = "503", description = "Executor temporariamente indisponível.")
    })
    @GetMapping("/{project}/logs")
    Object logs(
            HttpServletRequest req,
            @PathVariable String project,
            @RequestParam(defaultValue = "100") int tail) {
        security.rate("logs:" + req.getRemoteAddr(), 120);
        return projects.logs(req, id(project), tail);
    }
}

@Tag(name = "Saúde", description = "Verificações de disponibilidade (liveness) e prontidão (readiness) da API.")
@RestController
@RequestMapping(Api.PREFIX + "/health")
class HealthController {
    private final Db db;

    HealthController(Db db) {
        this.db = db;
    }

    @Operation(summary = "Liveness probe", description = "Indica se o processo da API está em execução.")
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "Aplicação ativa.")
    @GetMapping("/live")
    Object live() {
        return java.util.Map.of("status", "ok");
    }

    @Operation(summary = "Readiness probe", description = "Verifica conectividade com o banco de dados PostgreSQL.")
    @SecurityRequirements
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "API pronta para receber tráfego."),
        @ApiResponse(responseCode = "503", description = "Banco de dados temporariamente indisponível.")
    })
    @GetMapping("/ready")
    Object ready() {
        try {
            db.one("select 1 as ready");
        } catch (org.springframework.dao.DataAccessException failure) {
            throw problem(503, "DATABASE_UNAVAILABLE", "Banco temporariamente indisponível.");
        }
        return live();
    }
}

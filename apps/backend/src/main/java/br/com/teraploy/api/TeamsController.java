package br.com.teraploy.api;

import static br.com.teraploy.api.Api.*;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(
        name = "Equipes e Administração",
        description = "Gestão de equipes, membros, usuários, convites, governança de repositórios e auditoria.")
@RestController
@RequestMapping(Api.PREFIX)
class TeamsController {
    @Schema(name = "TeamCreate", description = "Dados para criação de uma equipe.")
    record Name(
            @Schema(description = "Nome da equipe.", example = "Plataforma")
                    @NotBlank @Size(min = 2, max = 100) String name) {}

    @Schema(name = "TeamMemberUpdate", description = "Papel e capacidades delegadas de um membro na equipe.")
    record Member(
            @Schema(description = "Papel na equipe (DEVELOPER ou VIEWER).")
                    @NotNull TeamsService.Role role,
            @Schema(description = "Lista de capacidades operacionais concedidas.")
                    @Size(max = 7) List<@NotBlank String> capabilities) {}

    @Schema(name = "TeamLeaderDesignate", description = "Configuração de liderança e teto de delegação de um membro.")
    record Leader(
            @Schema(description = "Indica se o membro é líder da equipe.")
                    @NotNull Boolean leader,
            @Schema(description = "Capacidades que o líder pode delegar na equipe.")
                    @Size(max = 7) List<@NotBlank String> delegation) {}

    @Schema(name = "AdminUserUpdate", description = "Alteração de privilégios administrativos ou status de ativação do usuário.")
    record UserUpdate(
            @Schema(description = "Define se o usuário possui papel global de administrador.")
                    Boolean admin,
            @Schema(description = "Define se a conta está ativa.")
                    Boolean active) {}

    @Schema(name = "AdminInviteCreate", description = "Dados para emissão de convite a um novo usuário.")
    record Invite(
            @Schema(description = "E-mail do convidado.", example = "dev@teraploy.local")
                    @NotBlank @Email @Size(max = 254) String email,
            @Schema(description = "UUID da equipe inicial.", format = "uuid")
                    @NotBlank String teamId,
            @Schema(description = "Papel inicial na equipe.")
                    @NotNull TeamsService.Role role) {}

    @Schema(name = "ApprovedRepositoryCreate", description = "Cadastro administrativo de repositório GitHub aprovado.")
    record Repository(
            @Schema(description = "ID numérico do repositório no GitHub.", example = "123456789")
                    @NotNull @Positive Integer repositoryId,
            @Schema(description = "ID da instalação/proprietário no GitHub.", example = "987654321")
                    @NotNull @Pattern(regexp = "[1-9][0-9]{0,19}") String installationId,
            @Schema(description = "Nome completo do repositório (owner/repo).", example = "terabits/app-demo")
                    @NotNull @Size(max = 180) @Pattern(regexp = "[A-Za-z0-9_-]+/[A-Za-z0-9_.-]+")
                    String fullName,
            @Schema(description = "Arquivo de workflow autorizado.", example = "deploy.yml")
                    @NotNull @Pattern(regexp = ProjectsService.WORKFLOW) String workflowFile,
            @Schema(description = "Branches autorizadas para deploy.")
                    @NotEmpty @Size(max = 30) List<@NotBlank String> branches,
            @Schema(description = "Endereço da imagem OCI no GHCR.", example = "ghcr.io/terabits/app-demo")
                    @NotNull @Size(max = 180) @Pattern(regexp = "ghcr\\.io/[a-z0-9_-]+/[a-z0-9_.-]+")
                    String image) {}

    private final TeamsService teams;
    private final SecuritySupport security;

    private final InvitationDelivery delivery;

    TeamsController(TeamsService teams, SecuritySupport security, InvitationDelivery delivery) {
        this.delivery = delivery;
        this.teams = teams;
        this.security = security;
    }

    @Operation(summary = "Listar equipes", description = "Retorna as equipes visíveis ao usuário autenticado.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Lista paginada de equipes."),
        @ApiResponse(responseCode = "401", description = "Sessão inválida ou expirada.")
    })
    @GetMapping("/teams")
    Object teams(
            HttpServletRequest req,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return teams.list(security.actor(req), Cursor.of(cursor, limit));
    }

    @Operation(summary = "Criar equipe", description = "Cria uma nova equipe (requer permissão de administrador).")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Equipe criada."),
        @ApiResponse(responseCode = "400", description = "Nome inválido."),
        @ApiResponse(responseCode = "403", description = "Acesso restrito a administradores."),
        @ApiResponse(responseCode = "409", description = "Já existe equipe com este nome.")
    })
    @PostMapping("/teams")
    @ResponseStatus(HttpStatus.CREATED)
    Object create(HttpServletRequest req, @RequestBody @Valid Name input) {
        if (input.name().strip().length() < 2) throw invalidInput();
        return teams.create(req, input.name().strip());
    }

    @Operation(summary = "Listar membros da equipe", description = "Retorna os membros e capacidades efetivas de uma equipe.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Lista paginada de membros."),
        @ApiResponse(responseCode = "404", description = "Equipe não encontrada.")
    })
    @GetMapping("/teams/{team}/members")
    Object members(
            HttpServletRequest req,
            @PathVariable String team,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return teams.members(security.actor(req), id(team), Cursor.of(cursor, limit));
    }

    @Operation(summary = "Adicionar ou atualizar membro", description = "Define papel e capacidades de um usuário na equipe.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Vínculo atualizado."),
        @ApiResponse(responseCode = "403", description = "Sem permissão para gerenciar membros.")
    })
    @PutMapping("/teams/{team}/members/{user}")
    Object member(
            HttpServletRequest req,
            @PathVariable String team,
            @PathVariable String user,
            @RequestBody @Valid Member input) {
        return teams.changeMember(req, id(team), id(user), input.role(), input.capabilities());
    }

    @Operation(summary = "Remover membro da equipe", description = "Remove o vínculo de um usuário com a equipe.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Membro removido."),
        @ApiResponse(responseCode = "403", description = "Sem permissão.")
    })
    @DeleteMapping("/teams/{team}/members/{user}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(HttpServletRequest req, @PathVariable String team, @PathVariable String user) {
        teams.changeMember(req, id(team), id(user), null, List.of());
    }

    @Operation(summary = "Designar líder de equipe", description = "Define status de liderança e teto de delegação (apenas ADMIN).")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Liderança atualizada."),
        @ApiResponse(responseCode = "403", description = "Acesso restrito a administradores.")
    })
    @PatchMapping("/admin/teams/{team}/members/{user}")
    Object designate(
            HttpServletRequest req,
            @PathVariable String team,
            @PathVariable String user,
            @RequestBody @Valid Leader input) {
        return teams.designate(req, id(team), id(user), input.leader(), input.delegation());
    }

    @Operation(summary = "Listar usuários", description = "Retorna todos os usuários cadastrados (apenas ADMIN).")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Lista paginada de usuários."),
        @ApiResponse(responseCode = "403", description = "Acesso restrito a administradores.")
    })
    @GetMapping("/admin/users")
    Object users(
            HttpServletRequest req,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return teams.users(security.actor(req), Cursor.of(cursor, limit));
    }

    @Operation(summary = "Atualizar usuário", description = "Altera status ativo ou papel de administrador de um usuário (apenas ADMIN).")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Usuário atualizado."),
        @ApiResponse(responseCode = "403", description = "Acesso restrito a administradores."),
        @ApiResponse(responseCode = "409", description = "Conflito com regra administrativa.")
    })
    @PatchMapping("/admin/users/{user}")
    Object setUser(
            HttpServletRequest req,
            @PathVariable String user,
            @RequestBody @Valid UserUpdate input) {
        return teams.updateUser(req, id(user), input.admin(), input.active());
    }

    @Operation(summary = "Emitir redefinição de senha", description = "Gera um token de redefinição de senha para o usuário (apenas ADMIN).")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Token de redefinição emitido."),
        @ApiResponse(responseCode = "403", description = "Acesso restrito a administradores.")
    })
    @PostMapping("/admin/users/{user}/password-reset")
    @ResponseStatus(HttpStatus.CREATED)
    Object reset(HttpServletRequest req, @PathVariable String user) {
        security.rate("reset-admin:" + req.getRemoteAddr(), 20);
        return teams.issueReset(req, id(user));
    }

    @Operation(summary = "Listar convites", description = "Retorna convites emitidos (apenas ADMIN).")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Lista paginada de convites."),
        @ApiResponse(responseCode = "403", description = "Acesso restrito a administradores.")
    })
    @GetMapping("/admin/invitations")
    Object invitations(
            HttpServletRequest req,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return teams.invitations(security.actor(req), Cursor.of(cursor, limit));
    }

    @Operation(summary = "Criar convite", description = "Emite um convite de ingresso para uma equipe (apenas ADMIN).")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Convite criado."),
        @ApiResponse(responseCode = "400", description = "Dados inválidos."),
        @ApiResponse(responseCode = "403", description = "Acesso restrito a administradores.")
    })
    @PostMapping("/admin/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    Object invite(HttpServletRequest req, @RequestBody @Valid Invite input) {
        security.rate("invite:" + req.getRemoteAddr(), 20);
        return delivery.send(
                teams.invite(
                        req, AuthService.email(input.email()), id(input.teamId()), input.role()));
    }

    @Operation(summary = "Revogar convite", description = "Revoga um convite pendente (apenas ADMIN).")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Convite revogado."),
        @ApiResponse(responseCode = "403", description = "Acesso restrito a administradores.")
    })
    @DeleteMapping("/admin/invitations/{invitation}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(HttpServletRequest req, @PathVariable String invitation) {
        teams.revokeInvite(req, id(invitation));
    }

    @Operation(summary = "Listar repositórios aprovados da equipe", description = "Retorna os repositórios GitHub vinculados à equipe informada.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Lista de repositórios aprovados."),
        @ApiResponse(responseCode = "403", description = "Sem acesso à equipe.")
    })
    @GetMapping("/github/repositories")
    Object repositories(HttpServletRequest req, @RequestParam String teamId) {
        return teams.repositories(security.actor(req), id(teamId));
    }

    @Operation(summary = "Aprovar repositório", description = "Cadastra ou atualiza um repositório aprovado na plataforma (apenas ADMIN).")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Repositório aprovado."),
        @ApiResponse(responseCode = "403", description = "Acesso restrito a administradores.")
    })
    @PostMapping("/admin/approved-repos")
    @ResponseStatus(HttpStatus.CREATED)
    Object approve(HttpServletRequest req, @RequestBody @Valid Repository input) {
        return teams.approve(req, input);
    }

    @Operation(summary = "Vincular repositório à equipe", description = "Autoriza uma equipe a criar projetos com um repositório aprovado (apenas ADMIN).")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Repositório vinculado."),
        @ApiResponse(responseCode = "403", description = "Acesso restrito a administradores.")
    })
    @PutMapping("/admin/teams/{team}/repos/{repo}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void link(HttpServletRequest req, @PathVariable String team, @PathVariable int repo) {
        if (repo <= 0) throw invalidInput();
        teams.link(req, id(team), repo, true);
    }

    @Operation(summary = "Desvincular repositório da equipe", description = "Remove a autorização de uso do repositório pela equipe (apenas ADMIN).")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Repositório desvinculado."),
        @ApiResponse(responseCode = "403", description = "Acesso restrito a administradores.")
    })
    @DeleteMapping("/admin/teams/{team}/repos/{repo}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unlink(HttpServletRequest req, @PathVariable String team, @PathVariable int repo) {
        if (repo <= 0) throw invalidInput();
        teams.link(req, id(team), repo, false);
    }

    @Operation(summary = "Consultar eventos de auditoria", description = "Lista eventos de auditoria filtrados opcionalmente por equipe.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Lista paginada de eventos de auditoria."),
        @ApiResponse(responseCode = "403", description = "Sem permissão de auditoria.")
    })
    @GetMapping("/audit")
    Object audit(
            HttpServletRequest req,
            @RequestParam(required = false) String teamId,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return teams.audit(
                security.actor(req), teamId == null ? null : id(teamId), Cursor.of(cursor, limit));
    }
}

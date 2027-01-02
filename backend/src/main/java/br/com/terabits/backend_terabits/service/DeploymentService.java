package br.com.terabits.backend_terabits.service;

import br.com.terabits.backend_terabits.domain.entity.Application;
import br.com.terabits.backend_terabits.domain.entity.Deployment;
import br.com.terabits.backend_terabits.domain.entity.User;
import br.com.terabits.backend_terabits.domain.enums.DeployStatus;
import br.com.terabits.backend_terabits.domain.repository.ApplicationRepository;
import br.com.terabits.backend_terabits.domain.repository.DeploymentRepository;
import br.com.terabits.backend_terabits.domain.repository.UserRepository;
import br.com.terabits.backend_terabits.infrastructure.github.GitHubActionsService;
import br.com.terabits.backend_terabits.infrastructure.github.GitHubSetupService;
import br.com.terabits.backend_terabits.infrastructure.github.PublicUrlProvider;
import br.com.terabits.backend_terabits.infrastructure.vps.VpsSshService;
import br.com.terabits.backend_terabits.security.InputSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class DeploymentService {

    private static final Logger log = LoggerFactory.getLogger(DeploymentService.class);

    // O run-name do modelo de workflow carrega o ID do deploy.
    private static final Pattern RUN_TITLE = Pattern.compile("Terabits deploy ([0-9a-fA-F-]{36})");
    // Folga para a diferença entre o relógio do servidor e o do GitHub.
    private static final Duration CLOCK_SKEW = Duration.ofMinutes(1);
    // Tempo máximo entre registrar o deploy e o GitHub criar a execução.
    private static final Duration DISPATCH_WINDOW = Duration.ofMinutes(2);

    private final DeploymentRepository deploymentRepository;
    private final ApplicationRepository applicationRepository;
    private final UserRepository userRepository;
    private final ApplicationService applicationService;
    private final GitHubActionsService gitHubActionsService;
    private final VpsSshService vpsSshService;
    private final InputSanitizer sanitizer;
    private final GitHubSetupService setupService;
    private final GitHubTokenService tokenService;
    private final PublicUrlProvider publicUrl;

    public DeploymentService(
        DeploymentRepository deploymentRepository,
        ApplicationRepository applicationRepository,
        UserRepository userRepository,
        ApplicationService applicationService,
        GitHubActionsService gitHubActionsService,
        VpsSshService vpsSshService,
        InputSanitizer sanitizer,
        GitHubSetupService setupService,
        GitHubTokenService tokenService,
        PublicUrlProvider publicUrl
    ) {
        this.setupService = setupService;
        this.tokenService = tokenService;
        this.publicUrl = publicUrl;
        this.deploymentRepository = deploymentRepository;
        this.applicationRepository = applicationRepository;
        this.userRepository = userRepository;
        this.applicationService = applicationService;
        this.gitHubActionsService = gitHubActionsService;
        this.vpsSshService = vpsSshService;
        this.sanitizer = sanitizer;
    }

    public record DeploymentResponse(
        UUID id,
        Long deployNumber,
        UUID applicationId,
        Long githubRunId,
        String gitRef,
        String imageTag,
        DeployStatus status,
        boolean rollback,
        String errorMessage,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt
    ) {}

    @Transactional
    public DeploymentResponse triggerDeploy(UUID appId, UUID userId, String customRef) {
        Application app = applicationService.findOwnedOrThrow(appId, userId);
        failStaleDeploys(app, userId);
        requireNoActiveDeploy(app);

        User user = userRepository.findById(userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Utilizador não encontrado."));

        String gitRef = (customRef == null || customRef.isBlank())
            ? app.getBranch()
            : sanitizer.sanitizeGitRef(customRef.trim());

        Deployment deployment = new Deployment();
        deployment.setApplication(app);
        deployment.setTriggeredBy(user);
        deployment.setGitRef(gitRef);
        deployment.setStatus(DeployStatus.QUEUED);
        deployment.setRollback(false);

        Deployment saved = deploymentRepository.saveAndFlush(deployment);

        try {
            dispatch(app, userId, gitRef, saved);
        } catch (RuntimeException e) {
            // O disparo falhou: registra o motivo em vez de deixar o deploy em fila para sempre.
            saved.setStatus(DeployStatus.ERROR);
            saved.setErrorMessage(dispatchError(e));
            saved.setFinishedAt(OffsetDateTime.now());
            saved = deploymentRepository.save(saved);
        }

        return toResponse(saved);
    }

    private void dispatch(Application app, UUID userId, String gitRef, Deployment deployment) {
        String url = publicUrl.get().orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
            "O GitHub não alcança este servidor. Inicie o túnel (python infra/scripts/tunnel.py) ou defina PUBLIC_URL."));
        String token = tokenService.tokenOf(userId);
        String owner = app.getRepoOwner();
        String repo = app.getRepoName();

        setupService.ensureWorkflow(token, owner, repo, app.getWorkflowFile(), null);
        setupService.ensureWorkflow(token, owner, repo, app.getWorkflowFile(), gitRef);
        setupService.ensureWebhook(token, owner, repo, url);
        gitHubActionsService.triggerWorkflowDispatch(token, owner, repo, app.getWorkflowFile(), gitRef,
            Map.of("app_slug", app.getSlug(), "deployment_id", deployment.getId().toString()));
    }

    private String dispatchError(RuntimeException e) {
        if (e instanceof ResponseStatusException status) {
            return status.getReason();
        }
        if (e instanceof RestClientResponseException github) {
            return "O GitHub recusou o disparo (HTTP " + github.getStatusCode().value() + "): "
                + github.getResponseBodyAsString();
        }
        return "Falha ao disparar o workflow: " + e.getMessage();
    }

    private static final List<DeployStatus> ACTIVE =
        List.of(DeployStatus.QUEUED, DeployStatus.BUILDING, DeployStatus.PUBLISHING);

    private void requireNoActiveDeploy(Application app) {
        if (deploymentRepository.existsByApplicationIdAndStatusIn(app.getId(), ACTIVE)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Já existe um deploy em andamento para esta aplicação.");
        }
    }

    // Sem resposta do GitHub em 30 minutos, o deploy é considerado perdido.
    private void failStaleDeploys(Application app, UUID userId) {
        OffsetDateTime limit = OffsetDateTime.now().minusMinutes(30);
        deploymentRepository.findByApplicationIdOrderByStartedAtDesc(app.getId()).stream()
            .filter(d -> ACTIVE.contains(d.getStatus()) && d.getStartedAt().isBefore(limit))
            .forEach(d -> {
                cancelRun(app, userId, d);
                d.setStatus(DeployStatus.ERROR);
                d.setErrorMessage("Sem retorno do GitHub em 30 minutos.");
                d.setFinishedAt(OffsetDateTime.now());
                deploymentRepository.saveAndFlush(d);
            });
    }

    // Melhor esforço: falhar ao cancelar não impede o restante da operação.
    private void cancelRun(Application app, UUID userId, Deployment deployment) {
        if (deployment.getGithubRunId() == null) {
            return;
        }
        try {
            gitHubActionsService.cancelWorkflowRun(tokenService.tokenOf(userId),
                app.getRepoOwner(), app.getRepoName(), deployment.getGithubRunId());
        } catch (RuntimeException e) {
            log.warn("Não foi possível cancelar a execução {}: {}", deployment.getGithubRunId(), e.getMessage());
        }
    }

    @Transactional
    public void deleteApplication(UUID appId, UUID userId) {
        Application app = applicationService.findOwnedOrThrow(appId, userId);
        // Excluir não é bloqueado por deploy em andamento: um deploy preso (túnel fora do ar,
        // por exemplo) impediria a exclusão por até 30 minutos.
        deploymentRepository.findByApplicationIdOrderByStartedAtDesc(app.getId()).stream()
            .filter(d -> ACTIVE.contains(d.getStatus()))
            .forEach(d -> cancelRun(app, userId, d));
        vpsSshService.removeApplication(app.getSlug());
        deploymentRepository.deleteAll(deploymentRepository.findByApplicationIdOrderByStartedAtDesc(app.getId()));
        deploymentRepository.flush();
        applicationRepository.delete(app);
    }

    @Transactional
    public DeploymentResponse rollback(UUID appId, UUID targetDeploymentId, UUID userId) {
        Application app = applicationService.findOwnedOrThrow(appId, userId);
        requireNoActiveDeploy(app);
        Deployment target = deploymentRepository.findById(targetDeploymentId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Deploy alvo não encontrado."));

        if (!target.getApplication().getId().equals(app.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "O deploy selecionado não pertence a esta aplicação.");
        }
        if (target.getImageTag() == null || target.getImageTag().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "O deploy selecionado não possui uma imagem Docker válida para rollback.");
        }

        User user = userRepository.findById(userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Utilizador não encontrado."));

        String imageTag = sanitizer.sanitizeImageTag(target.getImageTag());

        Deployment rollbackDeploy = new Deployment();
        rollbackDeploy.setApplication(app);
        rollbackDeploy.setTriggeredBy(user);
        rollbackDeploy.setGitRef(target.getGitRef());
        rollbackDeploy.setImageTag(imageTag);
        rollbackDeploy.setStatus(DeployStatus.PUBLISHING);
        rollbackDeploy.setRollback(true);

        Deployment saved = deploymentRepository.saveAndFlush(rollbackDeploy);

        publishToVpsAndPromote(app, saved, imageTag);
        return toResponse(deploymentRepository.save(saved));
    }

    @Transactional
    public void handleGitHubWorkflowEvent(
        String action,
        Long runId,
        String headBranch,
        String headSha,
        String conclusion,
        String repoOwner,
        String repoName,
        String runTitle,
        OffsetDateTime runCreatedAt
    ) {
        Deployment deployment = deploymentRepository.findByGithubRunId(runId).orElse(null);

        if (deployment == null) {
            List<Application> apps = applicationRepository.findAll().stream()
                .filter(a -> a.getRepoOwner().equalsIgnoreCase(repoOwner) && a.getRepoName().equalsIgnoreCase(repoName))
                .toList();

            deployment = findDeploymentForRun(apps, headBranch, runTitle, runCreatedAt);
            if (deployment == null) {
                return;
            }
            deployment.setGithubRunId(runId);
        }

        // Deploy encerrado não volta: um evento atrasado não pode publicar a imagem.
        if (!ACTIVE.contains(deployment.getStatus())) {
            return;
        }

        Application app = deployment.getApplication();

        // "requested" só informa que a execução foi criada: ela continua na fila.
        if ("requested".equalsIgnoreCase(action)) {
            deploymentRepository.save(deployment);
            return;
        }

        if ("in_progress".equalsIgnoreCase(action)) {
            deployment.setStatus(DeployStatus.BUILDING);
            deploymentRepository.save(deployment);
            return;
        }

        if ("completed".equalsIgnoreCase(action)) {
            if (!"success".equalsIgnoreCase(conclusion)) {
                deployment.setStatus(DeployStatus.ERROR);
                deployment.setErrorMessage("GitHub Actions finalizou com status: " + conclusion);
                deployment.setFinishedAt(OffsetDateTime.now());
                deploymentRepository.save(deployment);
                return;
            }

            String shortSha = (headSha != null && headSha.length() >= 7) ? headSha.substring(0, 7) : "latest";
            String imageTag = String.format("ghcr.io/%s/%s:%s",
                app.getRepoOwner().toLowerCase(),
                app.getRepoName().toLowerCase(),
                shortSha
            );

            deployment.setImageTag(imageTag);
            deployment.setStatus(DeployStatus.PUBLISHING);
            deploymentRepository.saveAndFlush(deployment);

            publishToVpsAndPromote(app, deployment, imageTag);
            deploymentRepository.save(deployment);
        }
    }

    /** Deploy a que pertence uma execução ainda desconhecida; nulo = ignorar o evento. */
    private Deployment findDeploymentForRun(List<Application> apps, String headBranch,
                                            String runTitle, OffsetDateTime runCreatedAt) {
        Matcher title = RUN_TITLE.matcher(runTitle == null ? "" : runTitle);
        if (title.find()) {
            UUID id = UUID.fromString(title.group(1));
            return apps.stream()
                .flatMap(a -> deploymentRepository.findByApplicationIdOrderByStartedAtDesc(a.getId()).stream())
                .filter(d -> id.equals(d.getId()) && d.getGithubRunId() == null)
                .findFirst()
                .orElse(null);
        }

        // Workflow antigo, sem o ID no título: decide pelo horário da execução.
        // Execução anterior ao projeto é de um projeto já excluído.
        List<Application> eligible = apps.stream()
            .filter(a -> runCreatedAt == null || a.getCreatedAt() == null
                || !runCreatedAt.isBefore(a.getCreatedAt().minus(CLOCK_SKEW)))
            .toList();
        if (eligible.isEmpty()) {
            return null;
        }

        List<Deployment> deployments = eligible.stream()
            .flatMap(a -> deploymentRepository.findByApplicationIdOrderByStartedAtDesc(a.getId()).stream())
            .toList();
        var unlinked = deployments.stream().filter(d -> d.getGithubRunId() == null && !d.isRollback());

        if (runCreatedAt == null) {
            var queued = unlinked.filter(d -> d.getStatus() == DeployStatus.QUEUED).findFirst();
            if (queued.isPresent()) {
                return queued.get();
            }
        } else {
            var closest = unlinked
                .filter(d -> !runCreatedAt.isBefore(d.getStartedAt().minus(CLOCK_SKEW))
                    && !runCreatedAt.isAfter(d.getStartedAt().plus(DISPATCH_WINDOW)))
                .min(Comparator.comparing(d -> Duration.between(d.getStartedAt(), runCreatedAt).abs()));
            if (closest.isPresent()) {
                return closest.get();
            }
            // Mais antiga que um deploy já pedido: é sobra de outra tentativa.
            if (deployments.stream().anyMatch(d -> d.getStartedAt().isAfter(runCreatedAt))) {
                return null;
            }
        }

        // Execução disparada fora do Terabits.
        Application app = eligible.get(0);
        Deployment created = new Deployment();
        created.setApplication(app);
        created.setGitRef(headBranch != null ? headBranch : app.getBranch());
        return created;
    }

    @Transactional
    public List<DeploymentResponse> listByApplication(UUID appId, UUID userId) {
        // Encerra aqui os deploys perdidos: a tela bloqueia "Fazer Deploy" enquanto houver um em andamento.
        failStaleDeploys(applicationService.findOwnedOrThrow(appId, userId), userId);
        return deploymentRepository.findByApplicationIdOrderByStartedAtDesc(appId).stream()
            .map(this::toResponse)
            .toList();
    }

    @Transactional(readOnly = true)
    public String fetchLogs(UUID appId, UUID userId, int lines) {
        Application app = applicationService.findOwnedOrThrow(appId, userId);
        return vpsSshService.getContainerLogs(app.getSlug(), lines);
    }

    private void publishToVpsAndPromote(Application app, Deployment deployment, String imageTag) {
        try {
            Map<String, String> envVars = applicationService.getDecryptedEnvMap(app.getId());
            vpsSshService.deployContainer(
                app.getSlug(),
                imageTag,
                app.getExternalPort(),
                app.getInternalPort(),
                envVars
            );

            deploymentRepository.findByApplicationIdAndStatus(app.getId(), DeployStatus.ONLINE)
                .ifPresent(currentOnline -> {
                    currentOnline.setStatus(DeployStatus.COMPLETED);
                    deploymentRepository.saveAndFlush(currentOnline);
                });

            deployment.setStatus(DeployStatus.ONLINE);
            deployment.setFinishedAt(OffsetDateTime.now());
        } catch (Exception e) {
            deployment.setStatus(DeployStatus.ERROR);
            deployment.setErrorMessage(e.getMessage());
            deployment.setFinishedAt(OffsetDateTime.now());
        }
    }

    private DeploymentResponse toResponse(Deployment d) {
        return new DeploymentResponse(
            d.getId(),
            d.getDeployNumber(),
            d.getApplication().getId(),
            d.getGithubRunId(),
            d.getGitRef(),
            d.getImageTag(),
            d.getStatus(),
            d.isRollback(),
            d.getErrorMessage(),
            d.getStartedAt(),
            d.getFinishedAt()
        );
    }
}
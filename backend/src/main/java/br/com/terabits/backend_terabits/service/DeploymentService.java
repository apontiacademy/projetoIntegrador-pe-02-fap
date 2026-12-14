package br.com.terabits.backend_terabits.service;

import br.com.terabits.backend_terabits.domain.entity.Application;
import br.com.terabits.backend_terabits.domain.entity.Deployment;
import br.com.terabits.backend_terabits.domain.entity.User;
import br.com.terabits.backend_terabits.domain.enums.DeployStatus;
import br.com.terabits.backend_terabits.domain.repository.ApplicationRepository;
import br.com.terabits.backend_terabits.domain.repository.DeploymentRepository;
import br.com.terabits.backend_terabits.domain.repository.UserRepository;
import br.com.terabits.backend_terabits.infrastructure.github.GitHubActionsService;
import br.com.terabits.backend_terabits.infrastructure.vps.VpsSshService;
import br.com.terabits.backend_terabits.security.InputSanitizer;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class DeploymentService {

    private final DeploymentRepository deploymentRepository;
    private final ApplicationRepository applicationRepository;
    private final UserRepository userRepository;
    private final ApplicationService applicationService;
    private final GitHubActionsService gitHubActionsService;
    private final VpsSshService vpsSshService;
    private final InputSanitizer sanitizer;

    public DeploymentService(
        DeploymentRepository deploymentRepository,
        ApplicationRepository applicationRepository,
        UserRepository userRepository,
        ApplicationService applicationService,
        GitHubActionsService gitHubActionsService,
        VpsSshService vpsSshService,
        InputSanitizer sanitizer
    ) {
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
        Application app = applicationService.findEntityOrThrow(appId);

        boolean hasActiveDeploy = deploymentRepository.existsByApplicationIdAndStatusIn(
            app.getId(),
            List.of(DeployStatus.QUEUED, DeployStatus.BUILDING, DeployStatus.PUBLISHING)
        );
        if (hasActiveDeploy) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Já existe um deploy em andamento para esta aplicação.");
        }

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

        gitHubActionsService.triggerWorkflowDispatch(
            app.getRepoOwner(),
            app.getRepoName(),
            app.getWorkflowFile(),
            gitRef,
            Map.of(
                "app_slug", app.getSlug(),
                "deployment_id", saved.getId().toString()
            )
        );

        return toResponse(saved);
    }

    @Transactional
    public DeploymentResponse rollback(UUID appId, UUID targetDeploymentId, UUID userId) {
        Application app = applicationService.findEntityOrThrow(appId);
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
        String repoName
    ) {
        Deployment deployment = deploymentRepository.findByGithubRunId(runId).orElse(null);

        if (deployment == null) {
            Application app = applicationRepository.findAll().stream()
                .filter(a -> a.getRepoOwner().equalsIgnoreCase(repoOwner) && a.getRepoName().equalsIgnoreCase(repoName))
                .findFirst()
                .orElse(null);

            if (app == null) {
                return;
            }

            deployment = deploymentRepository.findByApplicationIdOrderByStartedAtDesc(app.getId()).stream()
                .filter(d -> d.getGithubRunId() == null && d.getStatus() == DeployStatus.QUEUED)
                .findFirst()
                .orElseGet(() -> {
                    Deployment created = new Deployment();
                    created.setApplication(app);
                    created.setGitRef(headBranch != null ? headBranch : app.getBranch());
                    return created;
                });

            deployment.setGithubRunId(runId);
        }

        Application app = deployment.getApplication();

        if ("requested".equalsIgnoreCase(action) || "in_progress".equalsIgnoreCase(action)) {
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

    @Transactional(readOnly = true)
    public List<DeploymentResponse> listByApplication(UUID appId) {
        applicationService.findEntityOrThrow(appId);
        return deploymentRepository.findByApplicationIdOrderByStartedAtDesc(appId).stream()
            .map(this::toResponse)
            .toList();
    }

    @Transactional(readOnly = true)
    public String fetchLogs(UUID appId, int lines) {
        Application app = applicationService.findEntityOrThrow(appId);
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
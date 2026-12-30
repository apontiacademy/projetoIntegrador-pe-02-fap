package br.com.terabits.backend_terabits.service;

import br.com.terabits.backend_terabits.domain.entity.Application;
import br.com.terabits.backend_terabits.domain.entity.Deployment;
import br.com.terabits.backend_terabits.domain.enums.DeployStatus;
import br.com.terabits.backend_terabits.domain.repository.ApplicationRepository;
import br.com.terabits.backend_terabits.domain.repository.DeploymentRepository;
import br.com.terabits.backend_terabits.infrastructure.github.GitHubActionsService;
import br.com.terabits.backend_terabits.infrastructure.vps.VpsSshService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DeploymentServiceTest {

    private final DeploymentRepository deployments = mock(DeploymentRepository.class);
    private final ApplicationRepository applications = mock(ApplicationRepository.class);
    private final ApplicationService applicationService = mock(ApplicationService.class);
    private final GitHubActionsService actions = mock(GitHubActionsService.class);
    private final VpsSshService vps = mock(VpsSshService.class);
    private final GitHubTokenService tokens = mock(GitHubTokenService.class);
    private final DeploymentService service = new DeploymentService(deployments, applications, null,
        applicationService, actions, vps, null, null, tokens, null);

    private final OffsetDateTime now = OffsetDateTime.now();
    private final Application app = new Application();

    @BeforeEach
    void preparar() {
        app.setId(UUID.randomUUID());
        app.setRepoOwner("dono");
        app.setRepoName("repo");
        app.setCreatedAt(now.minusHours(1));
        when(applications.findAll()).thenReturn(List.of(app));
    }

    private Deployment deploy(DeployStatus status, OffsetDateTime startedAt) {
        Deployment d = new Deployment();
        d.setId(UUID.randomUUID());
        d.setApplication(app);
        d.setStatus(status);
        d.setStartedAt(startedAt);
        when(deployments.findByApplicationIdOrderByStartedAtDesc(app.getId())).thenReturn(List.of(d));
        return d;
    }

    private void evento(String action, String conclusion, String title, OffsetDateTime createdAt) {
        service.handleGitHubWorkflowEvent(action, 7L, "main", "abcdef123", conclusion, "dono", "repo", title, createdAt);
    }

    @Test
    void execucaoCriadaContinuaNaFilaAteComecar() {
        Deployment d = deploy(DeployStatus.QUEUED, now);
        evento("requested", null, null, now);
        assertEquals(DeployStatus.QUEUED, d.getStatus());
        assertEquals(7L, d.getGithubRunId());

        when(deployments.findByGithubRunId(7L)).thenReturn(java.util.Optional.of(d));
        evento("in_progress", null, null, now);
        assertEquals(DeployStatus.BUILDING, d.getStatus());
    }

    @Test
    void execucaoDeProjetoExcluidoEhIgnorada() {
        Deployment d = deploy(DeployStatus.QUEUED, now);
        evento("completed", "success", null, now.minusHours(2));
        assertNull(d.getGithubRunId());
        verify(deployments, never()).save(any());
    }

    @Test
    void execucaoDeOutroDeployNaoEhAssociada() {
        Deployment d = deploy(DeployStatus.QUEUED, now);
        evento("completed", "success", "Terabits deploy " + UUID.randomUUID(), now);
        evento("completed", "success", null, now.minusMinutes(10));
        assertNull(d.getGithubRunId());
        verify(deployments, never()).save(any());
    }

    @Test
    void deployEncerradoNaoPublicaComEventoAtrasado() {
        Deployment d = deploy(DeployStatus.ERROR, now.minusMinutes(40));
        evento("completed", "success", null, now.minusMinutes(40));
        evento("completed", "success", "Terabits deploy " + d.getId(), now.minusMinutes(40));
        assertEquals(DeployStatus.ERROR, d.getStatus());
        verifyNoInteractions(vps);
    }

    @Test
    void excluirProjetoCancelaExecucaoAtiva() {
        UUID userId = UUID.randomUUID();
        Deployment d = deploy(DeployStatus.QUEUED, now);
        d.setGithubRunId(7L);
        when(applicationService.findOwnedOrThrow(app.getId(), userId)).thenReturn(app);
        when(tokens.tokenOf(userId)).thenReturn("token");

        service.deleteApplication(app.getId(), userId);

        verify(actions).cancelWorkflowRun("token", "dono", "repo", 7L);
        verify(applications).delete(app);
    }
}

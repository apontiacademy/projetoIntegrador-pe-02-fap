
package com.api.repository;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.api.entity.Application;
import com.api.entity.Deployment;
import com.api.entity.EnvVariable;
import com.api.entity.User;
import com.api.dto.response.ApplicationResponse;
import com.api.entity.enums.ApplicationStatus;
import com.api.entity.enums.DeploymentStatus;
import com.api.integration.ssh.DockerRemoteClient;
import com.api.exception.ExternalIntegrationException;
import com.api.service.ApplicationService;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RepositoryIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ApplicationRepository applicationRepository;

    @Autowired
    private EnvVariableRepository envVariableRepository;

    @Autowired
    private DeploymentRepository deploymentRepository;

    @Autowired
    private ApplicationService applicationService;

    @MockitoBean
    private DockerRemoteClient dockerRemoteClient;

    @Test
    void shouldPersistAndQueryAllEntities() {

        

        User user = new User();

        user.setGithubId(123456L);
        user.setGithubLogin("test-user");
        user.setName("Test User");
        user.setEmail("test@example.com");
        user.setEncryptedGithubToken("encrypted-token-test");
        user.setGithubTokenIv("iv-test");
        user.setGithubTokenTag("tag-test");

        user = userRepository.saveAndFlush(user);

        assertNotNull(user.getId());
        assertNotNull(user.getCreatedAt());
        assertTrue(userRepository.existsByGithubId(123456L));

        assertEquals(
            user.getId(),
            userRepository.findByGithubId(123456L)
                .orElseThrow().getId()
        );

        

        Application application = new Application();

        application.setOwner(user);
        application.setName("Test API");
        application.setSlug("test-api");
        application.setRepoOwner("test-user");
        application.setRepoName("test-repository");
        application.setBranch("main");
        application.setWorkflowFile("deploy.yml");
        application.setInternalPort(8080);
        application.setExternalPort(10001);
        application.setStatus(ApplicationStatus.CREATED);

        application = applicationRepository.saveAndFlush(application);

        assertNotNull(application.getId());
        assertTrue(applicationRepository.existsBySlug("test-api"));
        assertTrue(applicationRepository.existsByExternalPort(10001));

        assertEquals(
            application.getId(),
            applicationRepository.findBySlug("test-api")
                .orElseThrow().getId()
        );

        assertEquals(
            application.getId(),
            applicationRepository.findByExternalPort(10001)
                .orElseThrow().getId()
        );

        assertEquals(
            1,
            applicationRepository.findByOwnerId(user.getId()).size()
        );

        

        EnvVariable envVariable = new EnvVariable();

        envVariable.setApplication(application);
        envVariable.setVarKey("DB_PASSWORD");
        envVariable.setEncryptedValue("encrypted-value-test");
        envVariable.setIv("iv-test");
        envVariable.setAuthTag("auth-tag-test");

        envVariable = envVariableRepository.saveAndFlush(envVariable);

        assertNotNull(envVariable.getId());
        assertNotNull(envVariable.getUpdatedAt());

        assertEquals(
            1,
            envVariableRepository
                .findByApplicationId(application.getId()).size()
        );

        assertTrue(
            envVariableRepository.existsByApplicationAndVarKey(
                application,
                "DB_PASSWORD"
            )
        );

        

        Deployment firstDeployment = new Deployment();

        firstDeployment.setApplication(application);
        firstDeployment.setTriggeredBy(user);
        firstDeployment.setDeployId("deploy-001");
        firstDeployment.setImageTag("v1.0.0");
        firstDeployment.setStatus(DeploymentStatus.SUCCESS);
        firstDeployment.setRollback(false);
        firstDeployment.setStartedAt(Instant.now());
        firstDeployment.setFinishedAt(Instant.now());

        firstDeployment =
            deploymentRepository.saveAndFlush(firstDeployment);

        assertNotNull(firstDeployment.getId());

        

        Deployment secondDeployment = new Deployment();

        secondDeployment.setApplication(application);
        secondDeployment.setTriggeredBy(user);
        secondDeployment.setDeployId("deploy-002");
        secondDeployment.setImageTag("v1.0.1");
        secondDeployment.setStatus(DeploymentStatus.FAILED);
        secondDeployment.setRollback(false);
        secondDeployment.setErrorMessage("Test deployment failure");
        secondDeployment.setStartedAt(Instant.now());
        secondDeployment.setFinishedAt(Instant.now());

        secondDeployment =
            deploymentRepository.saveAndFlush(secondDeployment);

        assertNotNull(secondDeployment.getId());

        

        var history = deploymentRepository
            .findByApplicationIdOrderByIdDesc(application.getId());

        assertEquals(2, history.size());

        assertEquals(
            secondDeployment.getId(),
            history.get(0).getId()
        );

        assertEquals(
            firstDeployment.getId(),
            history.get(1).getId()
        );

        

        var lastSuccessfulDeployment = deploymentRepository
            .findFirstByApplicationAndStatusOrderByIdDesc(
                application,
                DeploymentStatus.SUCCESS
            );

        assertTrue(lastSuccessfulDeployment.isPresent());

        assertEquals(
            firstDeployment.getId(),
            lastSuccessfulDeployment.orElseThrow().getId()
        );

        System.out.println("T2 - Repository integration test passed!");
    }

    @Test
    void shouldDeleteFailedApplicationAndItsDependentRecords() {
        User user = createUser(123457L, "delete-test-user");

        Application application = createApplication(
            user,
            "delete-test-api",
            10002
        );

        EnvVariable envVariable = new EnvVariable();
        envVariable.setApplication(application);
        envVariable.setVarKey("API_KEY");
        envVariable.setEncryptedValue("encrypted-value");
        envVariable.setIv("iv");
        envVariable.setAuthTag("tag");
        envVariableRepository.saveAndFlush(envVariable);

        Deployment deployment = createDeployment(
            application,
            user,
            "failed-delete-deploy",
            DeploymentStatus.FAILED
        );
        deploymentRepository.saveAndFlush(deployment);

        applicationService.deleteApplication(user.getId(), application.getId());
        applicationRepository.flush();

        verify(dockerRemoteClient).removeApplication("delete-test-api");
        assertFalse(applicationRepository.existsById(application.getId()));
        assertTrue(envVariableRepository.findByApplicationId(application.getId()).isEmpty());
        assertTrue(deploymentRepository.findByApplicationId(application.getId()).isEmpty());
    }

    @Test
    void shouldKeepApplicationWhenRemoteCleanupFails() {
        User user = createUser(123459L, "remote-delete-failure-user");
        Application application = createApplication(
            user,
            "remote-delete-failure-api",
            10004
        );
        deploymentRepository.saveAndFlush(
            createDeployment(
                application,
                user,
                "remote-delete-failure-deploy",
                DeploymentStatus.FAILED
            )
        );
        doThrow(new ExternalIntegrationException("Remote cleanup failed"))
            .when(dockerRemoteClient)
            .removeApplication(application.getSlug());

        assertThrows(
            ExternalIntegrationException.class,
            () -> applicationService.deleteApplication(
                user.getId(),
                application.getId()
            )
        );

        assertTrue(applicationRepository.existsById(application.getId()));
        assertEquals(1, deploymentRepository.findByApplicationId(application.getId()).size());
        verify(dockerRemoteClient).removeApplication(application.getSlug());
    }

    @Test
    void shouldSkipRemoteCleanupForApplicationThatWasNeverDeployed() {
        User user = createUser(123460L, "never-deployed-user");
        Application application = createApplication(
            user,
            "never-deployed-api",
            10005
        );

        applicationService.deleteApplication(user.getId(), application.getId());

        assertFalse(applicationRepository.existsById(application.getId()));
        verify(dockerRemoteClient, never()).removeApplication(application.getSlug());
    }

    @Test
    void shouldNotDeleteApplicationWhileDeploymentIsActive() {
        User user = createUser(123458L, "active-deploy-test-user");
        Application application = createApplication(
            user,
            "active-deploy-test-api",
            10003
        );
        deploymentRepository.saveAndFlush(
            createDeployment(
                application,
                user,
                "active-delete-deploy",
                DeploymentStatus.PENDING
            )
        );

        ResponseStatusException exception = assertThrows(
            ResponseStatusException.class,
            () -> applicationService.deleteApplication(
                user.getId(),
                application.getId()
            )
        );

        assertEquals(409, exception.getStatusCode().value());
        assertTrue(applicationRepository.existsById(application.getId()));
    }

    @Test
    void shouldStopApplicationAndKeepItsConfiguration() {
        User user = createUser(123461L, "stop-app-test-user");
        Application application = createApplication(
            user,
            "stop-app-test-api",
            10006
        );
        application.setStatus(ApplicationStatus.ONLINE);
        applicationRepository.saveAndFlush(application);

        ApplicationResponse response = applicationService.stopApplication(
            user.getId(),
            application.getId()
        );
        applicationRepository.flush();

        assertEquals(ApplicationStatus.STOPPED, response.status());
        assertEquals(ApplicationStatus.STOPPED,
            applicationRepository.findById(application.getId()).orElseThrow().getStatus());
        verify(dockerRemoteClient).stopContainer(application.getSlug());
        assertTrue(applicationRepository.existsById(application.getId()));
    }

    @Test
    void shouldNotStopApplicationWhileDeploymentIsActive() {
        User user = createUser(123462L, "active-stop-test-user");
        Application application = createApplication(
            user,
            "active-stop-test-api",
            10007
        );
        applicationRepository.saveAndFlush(application);
        deploymentRepository.saveAndFlush(
            createDeployment(
                application,
                user,
                "active-stop-deploy",
                DeploymentStatus.RUNNING
            )
        );

        ResponseStatusException exception = assertThrows(
            ResponseStatusException.class,
            () -> applicationService.stopApplication(
                user.getId(),
                application.getId()
            )
        );

        assertEquals(409, exception.getStatusCode().value());
        verify(dockerRemoteClient, never()).stopContainer(application.getSlug());
    }

    private User createUser(Long githubId, String githubLogin) {
        User user = new User();
        user.setGithubId(githubId);
        user.setGithubLogin(githubLogin);
        user.setName(githubLogin);
        user.setEmail(githubLogin + "@example.com");
        user.setEncryptedGithubToken("encrypted-token");
        user.setGithubTokenIv("iv");
        user.setGithubTokenTag("tag");
        return userRepository.saveAndFlush(user);
    }

    private Application createApplication(User owner, String slug, int externalPort) {
        Application application = new Application();
        application.setOwner(owner);
        application.setName(slug);
        application.setSlug(slug);
        application.setRepoOwner(owner.getGithubLogin());
        application.setRepoName("repository");
        application.setWorkflowFile("deploy.yml");
        application.setInternalPort(8080);
        application.setExternalPort(externalPort);
        application.setStatus(ApplicationStatus.FAILED);
        return applicationRepository.saveAndFlush(application);
    }

    private Deployment createDeployment(
        Application application,
        User user,
        String deployId,
        DeploymentStatus status
    ) {
        Deployment deployment = new Deployment();
        deployment.setApplication(application);
        deployment.setTriggeredBy(user);
        deployment.setDeployId(deployId);
        deployment.setStatus(status);
        return deployment;
    }
}

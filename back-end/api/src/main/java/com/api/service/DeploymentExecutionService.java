package com.api.service;

import com.api.entity.Application;
import com.api.entity.Deployment;
import com.api.entity.EnvVariable;
import com.api.entity.enums.ApplicationStatus;
import com.api.entity.enums.DeploymentStatus;

import com.api.repository.DeploymentRepository;
import com.api.repository.EnvVariableRepository;

import com.api.integration.ssh.DockerRemoteClient;
import com.api.integration.ssh.SftpClient;

import com.api.exception.ExternalIntegrationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

@Service
public class DeploymentExecutionService {

    private static final Logger log = LoggerFactory.getLogger(DeploymentExecutionService.class);

    private final DeploymentRepository deploymentRepository;
    private final EnvVariableRepository envVariableRepository;
    private final CryptoService cryptoService;
    private final DockerRemoteClient dockerClient;
    private final SftpClient sftpClient;
    private final TransactionTemplate transactionTemplate;

    public DeploymentExecutionService(
            DeploymentRepository deploymentRepository,
            EnvVariableRepository envVariableRepository,
            CryptoService cryptoService,
            DockerRemoteClient dockerClient,
            SftpClient sftpClient,
            TransactionTemplate transactionTemplate
    ) {

        this.deploymentRepository = deploymentRepository;
        this.envVariableRepository = envVariableRepository;
        this.cryptoService = cryptoService;
        this.dockerClient = dockerClient;
        this.sftpClient = sftpClient;
        this.transactionTemplate = transactionTemplate;
    }

    public void execute(
            Long userId,
            Long deploymentId
    ) {

        ExecutionData data = loadExecutionData(
                userId,
                deploymentId
        );

        if (data == null) {
            return;
        }

        // Fixed, safe phase messages: never persist exception text, SSH output or secrets.
        String failureMessage = "Remote deployment preparation failed.";
        try {

            String image = buildImageReference(data);

            String envContent = buildEnvironmentFile(
                    data.variables()
            );

            failureMessage = "Remote image pull failed.";
            dockerClient.pullImage(image);
            failureMessage = "Remote environment preparation failed.";
            sftpClient.uploadEnvFile(
                    data.slug(),
                    envContent
            );

            failureMessage = "Remote container replacement failed.";
            dockerClient.stopContainer(data.slug());
            dockerClient.removeContainer(data.slug());
            failureMessage = "Remote container startup failed.";
            dockerClient.runContainer(
                    data.slug(),
                    image,
                    data.internalPort(),
                    data.externalPort()
            );

            failureMessage = "Remote container validation failed.";
            validateContainer(data.slug());
            failureMessage = "Remote deployment execution failed.";
            markSucceeded(userId, deploymentId);

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            markFailed(
                    userId,
                    deploymentId,
                    "Remote deployment was interrupted."
            );

        } catch (RuntimeException exception) {

            // The SSH client uses this fixed message when host verification or authentication fails.
            // Do not forward arbitrary integration exception messages to the user.
            if (exception instanceof ExternalIntegrationException
                    && "Could not establish a secure SSH connection.".equals(exception.getMessage())) {
                failureMessage = "Secure SSH connection failed.";
            }

            log.warn("Remote deployment {} failed: {} ({})",
                    deploymentId, failureMessage, exception.getClass().getSimpleName());
            markFailed(
                    userId,
                    deploymentId,
                    failureMessage
            );
        }
    }

    private ExecutionData loadExecutionData(
            Long userId,
            Long deploymentId
    ) {

        return transactionTemplate.execute(status -> {

            Deployment deployment =
                    deploymentRepository
                            .findByIdAndApplicationOwnerId(
                                    deploymentId,
                                    userId
                            )
                            .orElseThrow(
                                    () -> new ExternalIntegrationException(
                                            "Deployment was not found."
                                    )
                            );

            Application application =
                    deployment.getApplication();

            if (deployment.getStatus()
                    != DeploymentStatus.RUNNING
                    && deployment.getStatus()
                    != DeploymentStatus.ROLLBACK) {

                return null;
            }

            if (application.getStatus()
                    != ApplicationStatus.DEPLOYING) {

                return null;
            }

            List<EncryptedVariable> variables =
                    envVariableRepository
                            .findByApplicationId(
                                    application.getId()
                            )
                            .stream()
                            .map(this::mapVariable)
                            .toList();

            return new ExecutionData(
                    application.getSlug(),
                    application.getRepoOwner(),
                    application.getRepoName(),
                    deployment.getImageTag(),
                    application.getInternalPort(),
                    application.getExternalPort(),
                    variables
            );
        });
    }

    private EncryptedVariable mapVariable(
            EnvVariable variable
    ) {

        return new EncryptedVariable(
                variable.getVarKey(),
                variable.getEncryptedValue(),
                variable.getIv(),
                variable.getAuthTag()
        );
    }

    private String buildImageReference(
            ExecutionData data
    ) {

        if (data.imageTag() == null
                || data.imageTag().isBlank()) {

            throw new ExternalIntegrationException(
                    "Deployment image tag is missing."
            );
        }

        return "ghcr.io/"
                + data.repoOwner().toLowerCase(Locale.ROOT)
                + "/"
                + data.repoName().toLowerCase(Locale.ROOT)
                + ":"
                + data.imageTag();
    }

    private String buildEnvironmentFile(
            List<EncryptedVariable> variables
    ) {

        StringBuilder content = new StringBuilder();

        for (EncryptedVariable variable : variables) {

            String key = variable.key();

            if (key == null
                    || !key.matches("[A-Z_][A-Z0-9_]*")) {

                throw new ExternalIntegrationException(
                        "Invalid environment variable key."
                );
            }

            String value = cryptoService.decrypt(
                    variable.encryptedValue(),
                    variable.iv(),
                    variable.authTag()
            );

            if (value.contains("\n")
                    || value.contains("\r")
                    || value.contains("\0")) {

                throw new ExternalIntegrationException(
                        "Unsupported environment variable value."
                );
            }

            content.append(key)
                    .append("=")
                    .append(value)
                    .append("\n");
        }

        return content.toString();
    }

    private void validateContainer(
            String slug
    ) throws InterruptedException {

        for (int attempt = 0; attempt < 3; attempt++) {

            Thread.sleep(2000);

            if (!dockerClient.isContainerRunning(slug)) {

                throw new ExternalIntegrationException(
                        "Application container is not running."
                );
            }
        }
    }

    private void markSucceeded(
            Long userId,
            Long deploymentId
    ) {

        transactionTemplate.executeWithoutResult(status -> {

            deploymentRepository
                    .findByIdAndApplicationOwnerId(
                            deploymentId,
                            userId
                    )
                    .ifPresent(deployment -> {

                        if (!isActive(deployment)) {
                            return;
                        }

                        deployment.setStatus(
                                DeploymentStatus.SUCCEEDED
                        );

                        deployment.setFinishedAt(
                                Instant.now()
                        );

                        deployment.setErrorMessage(null);

                        deployment.getApplication()
                                .setStatus(
                                        ApplicationStatus.ONLINE
                                );

                        deploymentRepository.save(deployment);
                    });
        });
    }

    private void markFailed(
            Long userId,
            Long deploymentId,
            String message
    ) {

        transactionTemplate.executeWithoutResult(status -> {

            deploymentRepository
                    .findByIdAndApplicationOwnerId(
                            deploymentId,
                            userId
                    )
                    .ifPresent(deployment -> {

                        if (!isActive(deployment)) {
                            return;
                        }

                        deployment.setStatus(
                                DeploymentStatus.FAILED
                        );

                        deployment.setFinishedAt(
                                Instant.now()
                        );

                        deployment.setErrorMessage(message);

                        deployment.getApplication()
                                .setStatus(
                                        ApplicationStatus.FAILED
                                );

                        deploymentRepository.save(deployment);
                    });
        });
    }

    private boolean isActive(
            Deployment deployment
    ) {

        return deployment.getStatus()
                == DeploymentStatus.RUNNING
                || deployment.getStatus()
                == DeploymentStatus.ROLLBACK;
    }

    private record ExecutionData(
            String slug,
            String repoOwner,
            String repoName,
            String imageTag,
            int internalPort,
            int externalPort,
            List<EncryptedVariable> variables
    ) {

        @Override
        public String toString() {
            return "ExecutionData[REDACTED]";
        }
    }

    private record EncryptedVariable(
            String key,
            String encryptedValue,
            String iv,
            String authTag
    ) {

        @Override
        public String toString() {
            return "EncryptedVariable[REDACTED]";
        }
    }
}
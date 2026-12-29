
package com.api.service;

import com.api.dto.response.DeploymentAcceptedResponse;
import com.api.entity.Application;
import com.api.entity.Deployment;
import com.api.entity.enums.ApplicationStatus;
import com.api.entity.enums.DeploymentStatus;
import com.api.repository.ApplicationRepository;
import com.api.repository.DeploymentRepository;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DeploymentRollbackService {

    private static final Set<DeploymentStatus> ACTIVE_STATUSES =
        Set.of(
            DeploymentStatus.PENDING,
            DeploymentStatus.RUNNING,
            DeploymentStatus.ROLLBACK
        );

    private static final Set<DeploymentStatus> SUCCESS_STATUSES =
        Set.of(
            DeploymentStatus.SUCCESS,
            DeploymentStatus.SUCCEEDED
        );

    private final ApplicationRepository applicationRepository;
    private final DeploymentRepository deploymentRepository;

    public DeploymentRollbackService(
        ApplicationRepository applicationRepository,
        DeploymentRepository deploymentRepository
    ) {

        this.applicationRepository = applicationRepository;
        this.deploymentRepository = deploymentRepository;
    }

    @Transactional
    public DeploymentAcceptedResponse rollback(
        Long userId,
        Long deploymentId
    ) {

        Deployment currentDeployment = findDeployment(deploymentId);
        Application application = lockApplication(userId, currentDeployment);

        Deployment previousDeployment =
            deploymentRepository
                .findFirstByApplicationIdAndIdLessThanAndStatusInOrderByIdDesc(
                    application.getId(),
                    deploymentId,
                    SUCCESS_STATUSES
                )
                .orElseThrow(() ->
                    new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "No previous successful deployment found."
                    )
                );

        if (previousDeployment.getImageTag() == null
            || previousDeployment.getImageTag().isBlank()) {

            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Previous deployment has no valid image tag."
            );
        }

        return registerRollback(
            application,
            previousDeployment.getImageTag(),
            "Rollback registered. Awaiting remote execution."
        );
    }

    @Transactional
    public DeploymentAcceptedResponse restore(
        Long userId,
        Long deploymentId
    ) {

        Deployment target = findDeployment(deploymentId);
        Application application = lockApplication(userId, target);

        if (!SUCCESS_STATUSES.contains(target.getStatus())) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Selected deployment was not successful."
            );
        }

        if (target.getImageTag() == null
            || target.getImageTag().isBlank()) {

            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Selected deployment has no valid image tag."
            );
        }

        return registerRollback(
            application,
            target.getImageTag(),
            "Restore registered. Awaiting remote execution."
        );
    }

    private Deployment findDeployment(Long deploymentId) {
        return deploymentRepository.findById(deploymentId)
                .orElseThrow(() ->
                    new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Deployment not found."
                    )
                );
    }

    private Application lockApplication(
        Long userId,
        Deployment currentDeployment
    ) {

        Application currentApplication =
            currentDeployment.getApplication();

        if (!currentApplication.getOwner()
            .getId()
            .equals(userId)) {

            throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Access denied to this deployment."
            );
        }

        Long applicationId =
            currentApplication.getId();

        Application application =
            applicationRepository
                .findByIdAndOwnerIdForUpdate(
                    applicationId,
                    userId
                )
                .orElseThrow(() ->
                    new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Application not found."
                    )
                );

        boolean activeDeployment =
            deploymentRepository
                .existsByApplicationIdAndStatusIn(
                    applicationId,
                    ACTIVE_STATUSES
                );

        if (activeDeployment) {

            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "An active deployment already exists."
            );
        }

        return application;
    }

    private DeploymentAcceptedResponse registerRollback(
        Application application,
        String imageTag,
        String message
    ) {

        Deployment rollbackDeployment =
            new Deployment();

        rollbackDeployment.setApplication(application);

        rollbackDeployment.setTriggeredBy(
            application.getOwner()
        );

        rollbackDeployment.setDeployId(
            UUID.randomUUID().toString()
        );

        rollbackDeployment.setImageTag(
            imageTag
        );

        rollbackDeployment.setStatus(
            DeploymentStatus.ROLLBACK
        );

        rollbackDeployment.setRollback(true);
        rollbackDeployment.setStartedAt(Instant.now());
        rollbackDeployment.setFinishedAt(null);
        rollbackDeployment.setErrorMessage(null);

        application.setStatus(
            ApplicationStatus.DEPLOYING
        );

        applicationRepository.save(application);

        Deployment saved =
            deploymentRepository.saveAndFlush(
                rollbackDeployment
            );

        return DeploymentAcceptedResponse.from(
            saved,
            message
        );
    }
}

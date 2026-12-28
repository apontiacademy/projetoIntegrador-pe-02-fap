package com.api.service;


import com.api.dto.request.CreateApplicationRequest;
import com.api.dto.request.UpdateApplicationRequest;
import com.api.dto.response.ApplicationResponse;
import com.api.entity.Application;
import com.api.entity.User;
import com.api.entity.enums.ApplicationStatus;
import com.api.entity.enums.DeploymentStatus;
import com.api.integration.ssh.DockerRemoteClient;
import com.api.repository.ApplicationRepository;
import com.api.repository.DeploymentRepository;
import com.api.repository.EnvVariableRepository;
import com.api.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class ApplicationService {

    private static final String DEFAULT_BRANCH = "main";
    private static final String DEFAULT_WORKFLOW = ".github/workflows/deploy.yml";
    private static final int DEFAULT_INTERNAL_PORT = 8080;
    private static final int MAX_PORT_ATTEMPTS = 200;

    private final ApplicationRepository applicationRepository;
    private final DeploymentRepository deploymentRepository;
    private final EnvVariableRepository envVariableRepository;
    private final UserRepository userRepository;
    private final DockerRemoteClient dockerRemoteClient;
    private final int minPort;
    private final int maxPort;

    public ApplicationService(
            ApplicationRepository applicationRepository,
            DeploymentRepository deploymentRepository,
            EnvVariableRepository envVariableRepository,
            UserRepository userRepository,
            DockerRemoteClient dockerRemoteClient,
            @Value("${MIN_PORT:10000}") int minPort,
            @Value("${MAX_PORT:20000}") int maxPort
    ) {
        this.applicationRepository = applicationRepository;
        this.deploymentRepository = deploymentRepository;
        this.envVariableRepository = envVariableRepository;
        this.userRepository = userRepository;
        this.dockerRemoteClient = dockerRemoteClient;
        this.minPort = minPort;
        this.maxPort = maxPort;
    }

    @Transactional(readOnly = true)
    public List<ApplicationResponse> listByOwner(Long userId) {
        findUserOrThrow(userId);
        return applicationRepository.findByOwnerId(userId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public ApplicationResponse getById(Long userId, Long applicationId) {
        Application app = findOwnedApplicationOrThrow(userId, applicationId);
        return toResponse(app);
    }

    @Transactional
    public ApplicationResponse createApplication(Long userId, CreateApplicationRequest request) {
        User owner = findUserOrThrow(userId);

        String resolvedName = request.name().trim();
        String resolvedOwner = request.repoOwner().trim();
        String resolvedRepo = request.repoName().trim();
        String resolvedBranch = (request.branch() != null && !request.branch().isBlank())
                ? request.branch().trim()
                : DEFAULT_BRANCH;
        String resolvedWorkflow = (request.workflowFile() != null && !request.workflowFile().isBlank())
                ? request.workflowFile().trim()
                : DEFAULT_WORKFLOW;
        int resolvedInternalPort = request.internalPort() != null
                ? request.internalPort()
                : DEFAULT_INTERNAL_PORT;

        Application application = new Application();
        application.setOwner(owner);
        application.setName(resolvedName);
        application.setSlug(generateUniqueSlug(resolvedName));
        application.setRepoOwner(resolvedOwner);
        application.setRepoName(resolvedRepo);
        application.setBranch(resolvedBranch);
        application.setWorkflowFile(resolvedWorkflow);
        application.setInternalPort(resolvedInternalPort);
        application.setExternalPort(allocateExternalPort());
        application.setStatus(ApplicationStatus.CREATED);

        Application saved = applicationRepository.save(application);
        return toResponse(saved);
    }

    @Transactional
    public ApplicationResponse updateApplication(Long userId, Long applicationId, UpdateApplicationRequest request) {
        Application app = findOwnedApplicationOrThrow(userId, applicationId);

        if (request.name() != null && !request.name().isBlank()) {
            app.setName(request.name().trim());
        }
        if (request.branch() != null && !request.branch().isBlank()) {
            app.setBranch(request.branch().trim());
        }
        if (request.workflowFile() != null && !request.workflowFile().isBlank()) {
            app.setWorkflowFile(request.workflowFile().trim());
        }
        if (request.internalPort() != null) {
            app.setInternalPort(request.internalPort());
        }

        Application saved = applicationRepository.save(app);
        return toResponse(saved);
    }

    @Transactional
    public void deleteApplication(Long userId, Long applicationId) {
        Application app = findOwnedApplicationOrThrow(userId, applicationId);

        if (deploymentRepository.existsByApplicationIdAndStatusIn(
                applicationId,
                List.of(
                        DeploymentStatus.PENDING,
                        DeploymentStatus.RUNNING,
                        DeploymentStatus.ROLLBACK
                )
        )) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot delete an application while a deployment is in progress"
            );
        }

        if (deploymentRepository.existsByApplicationId(applicationId)) {
            dockerRemoteClient.removeApplication(app.getSlug());
        }

        envVariableRepository.deleteByApplicationId(applicationId);
        deploymentRepository.deleteByApplicationId(applicationId);
        applicationRepository.delete(app);
    }

    @Transactional
    public ApplicationResponse stopApplication(Long userId, Long applicationId) {
        Application app = findOwnedApplicationOrThrow(userId, applicationId);

        if (deploymentRepository.existsByApplicationIdAndStatusIn(
                applicationId,
                List.of(
                        DeploymentStatus.PENDING,
                        DeploymentStatus.RUNNING,
                        DeploymentStatus.ROLLBACK
                )
        )) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot stop an application while a deployment is in progress"
            );
        }

        dockerRemoteClient.stopContainer(app.getSlug());
        app.setStatus(ApplicationStatus.STOPPED);

        return toResponse(applicationRepository.save(app));
    }

    public String generateUniqueSlug(String name) {
        String normalized = Normalizer.normalize(name == null ? "" : name, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");

        String base = normalized.isBlank() ? "app" : normalized;

        for (int i = 0; i < 10; i++) {
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            String candidate = base + "-" + suffix;
            if (!applicationRepository.existsBySlug(candidate)) {
                return candidate;
            }
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Could not generate a unique slug");
    }

    public int allocateExternalPort() {
        if (minPort <= 0 || maxPort > 65535 || minPort > maxPort) {
            throw new IllegalStateException("Invalid port range configured (MIN_PORT / MAX_PORT)");
        }

        List<Application> existingApps = applicationRepository.findAll();
        Set<Integer> usedPorts = new HashSet<>();
        for (Application existing : existingApps) {
            if (existing.getExternalPort() != null) {
                usedPorts.add(existing.getExternalPort());
            }
        }

        int rangeSize = maxPort - minPort + 1;
        if (usedPorts.size() >= rangeSize) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No free external ports available in range");
        }

        for (int attempt = 0; attempt < MAX_PORT_ATTEMPTS; attempt++) {
            int candidate = ThreadLocalRandom.current().nextInt(minPort, maxPort + 1);
            if (!usedPorts.contains(candidate)) {
                return candidate;
            }
        }

        for (int port = minPort; port <= maxPort; port++) {
            if (!usedPorts.contains(port)) {
                return port;
            }
        }

        throw new ResponseStatusException(HttpStatus.CONFLICT, "Could not allocate an external port");
    }

    private User findUserOrThrow(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    }

    private Application findOwnedApplicationOrThrow(Long userId, Long applicationId) {
        Application app = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Application not found"));

        if (app.getOwner() == null || !app.getOwner().getId().equals(userId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied to this application");
        }
        return app;
    }

    private ApplicationResponse toResponse(Application app) {
        String fullName = app.getRepoOwner() + "/" + app.getRepoName();
        return new ApplicationResponse(
                app.getId(),
                app.getName(),
                app.getSlug(),
                fullName,
                app.getBranch(),
                app.getWorkflowFile(),
                app.getInternalPort(),
                app.getExternalPort(),
                app.getStatus(),
                app.getCreatedAt(),
                app.getUpdatedAt()
        );
    }
}

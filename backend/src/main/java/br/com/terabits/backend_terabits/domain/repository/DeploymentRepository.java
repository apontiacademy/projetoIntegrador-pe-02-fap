package br.com.terabits.backend_terabits.domain.repository;

import br.com.terabits.backend_terabits.domain.entity.Deployment;
import br.com.terabits.backend_terabits.domain.enums.DeployStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeploymentRepository extends JpaRepository<Deployment, UUID> {
    List<Deployment> findByApplicationIdOrderByStartedAtDesc(UUID applicationId);
    Optional<Deployment> findByApplicationIdAndStatus(UUID applicationId, DeployStatus status);
    Optional<Deployment> findByGithubRunId(Long githubRunId);
    boolean existsByApplicationIdAndStatusIn(UUID applicationId, List<DeployStatus> statuses);
}
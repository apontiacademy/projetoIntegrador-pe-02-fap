package br.com.terabits.backend_terabits.domain.repository;

import br.com.terabits.backend_terabits.domain.entity.Application;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApplicationRepository extends JpaRepository<Application, UUID> {
    List<Application> findByOwnerIdOrderByCreatedAtDesc(UUID ownerId);
    Optional<Application> findBySlug(String slug);
    boolean existsBySlug(String slug);
    boolean existsByExternalPort(Integer externalPort);

    @Query("SELECT a.externalPort FROM Application a")
    List<Integer> findAllAllocatedExternalPorts();
}
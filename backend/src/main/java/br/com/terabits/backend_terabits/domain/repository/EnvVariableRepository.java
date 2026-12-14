package br.com.terabits.backend_terabits.domain.repository;

import br.com.terabits.backend_terabits.domain.entity.EnvVariable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EnvVariableRepository extends JpaRepository<EnvVariable, UUID> {
    List<EnvVariable> findByApplicationIdOrderByKeyAsc(UUID applicationId);
    Optional<EnvVariable> findByApplicationIdAndKey(UUID applicationId, String key);
    void deleteByApplicationIdAndKey(UUID applicationId, String key);
}
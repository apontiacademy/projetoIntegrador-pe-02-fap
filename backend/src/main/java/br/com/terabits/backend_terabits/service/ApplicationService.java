package br.com.terabits.backend_terabits.service;

import br.com.terabits.backend_terabits.domain.entity.Application;
import br.com.terabits.backend_terabits.domain.entity.EnvVariable;
import br.com.terabits.backend_terabits.domain.entity.User;
import br.com.terabits.backend_terabits.domain.repository.ApplicationRepository;
import br.com.terabits.backend_terabits.domain.repository.EnvVariableRepository;
import br.com.terabits.backend_terabits.domain.repository.UserRepository;
import br.com.terabits.backend_terabits.security.CryptoService;
import br.com.terabits.backend_terabits.security.InputSanitizer;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class ApplicationService {

    private static final int MIN_EXTERNAL_PORT = 4000;
    private static final int MAX_EXTERNAL_PORT = 4020;

    private final ApplicationRepository applicationRepository;
    private final UserRepository userRepository;
    private final EnvVariableRepository envVariableRepository;
    private final CryptoService cryptoService;
    private final InputSanitizer sanitizer;

    public ApplicationService(
        ApplicationRepository applicationRepository,
        UserRepository userRepository,
        EnvVariableRepository envVariableRepository,
        CryptoService cryptoService,
        InputSanitizer sanitizer
    ) {
        this.applicationRepository = applicationRepository;
        this.userRepository = userRepository;
        this.envVariableRepository = envVariableRepository;
        this.cryptoService = cryptoService;
        this.sanitizer = sanitizer;
    }

    public record AppResponse(
        UUID id,
        String name,
        String slug,
        String repoOwner,
        String repoName,
        String branch,
        String workflowFile,
        Integer internalPort,
        Integer externalPort,
        OffsetDateTime createdAt
    ) {}

    public record EnvKeyResponse(
        UUID id,
        String key,
        OffsetDateTime updatedAt
    ) {}

    @Transactional
    public AppResponse create(
        UUID ownerId,
        String name,
        String rawSlug,
        String repoOwner,
        String repoName,
        String branch,
        String workflowFile,
        Integer internalPort
    ) {
        String slug = sanitizer.sanitizeSlug(rawSlug.trim().toLowerCase());
        // Os apps rodam no mesmo Docker da plataforma: o prefixo dela é reservado.
        if (slug.startsWith("terabits-")) {
            throw new IllegalArgumentException("O prefixo terabits- é reservado.");
        }
        if (applicationRepository.existsBySlug(slug)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Já existe uma aplicação com este slug.");
        }

        User owner = userRepository.findById(ownerId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Utilizador não encontrado."));

        int allocatedPort = allocateAvailableExternalPort();

        Application app = new Application();
        app.setOwner(owner);
        app.setName(name.trim());
        app.setSlug(slug);
        app.setRepoOwner(sanitizer.sanitizeRepoPart(repoOwner.trim()));
        app.setRepoName(sanitizer.sanitizeRepoPart(repoName.trim()));
        app.setBranch((branch == null || branch.isBlank()) ? "main" : sanitizer.sanitizeGitRef(branch.trim()));
        app.setWorkflowFile((workflowFile == null || workflowFile.isBlank()) ? "deployment.yml" : sanitizer.sanitizeWorkflowFile(workflowFile.trim()));
        app.setInternalPort(internalPort);
        app.setExternalPort(allocatedPort);

        return toResponse(applicationRepository.save(app));
    }

    @Transactional(readOnly = true)
    public List<AppResponse> listOwned(UUID userId) {
        return applicationRepository.findByOwnerIdOrderByCreatedAtDesc(userId).stream()
            .map(this::toResponse)
            .toList();
    }

    @Transactional(readOnly = true)
    public AppResponse getById(UUID appId, UUID userId) {
        return toResponse(findOwnedOrThrow(appId, userId));
    }

    @Transactional
    public AppResponse update(UUID appId, UUID userId, String name, String branch,
                              String workflowFile, Integer internalPort) {
        Application app = findOwnedOrThrow(appId, userId);
        app.setName(name.trim());
        app.setBranch(sanitizer.sanitizeGitRef(branch.trim()));
        app.setWorkflowFile(sanitizer.sanitizeWorkflowFile(workflowFile.trim()));
        app.setInternalPort(internalPort);
        return toResponse(applicationRepository.save(app));
    }

    @Transactional
    public EnvKeyResponse upsertEnvVariable(UUID appId, UUID userId, String rawKey, String plainValue) {
        Application app = findOwnedOrThrow(appId, userId);
        String key = sanitizer.sanitizeEnvKey(rawKey.trim());

        CryptoService.EncryptedPayload encrypted = cryptoService.encrypt(plainValue);

        EnvVariable env = envVariableRepository.findByApplicationIdAndKey(app.getId(), key)
            .orElseGet(EnvVariable::new);

        env.setApplication(app);
        env.setKey(key);
        env.setEncryptedValue(encrypted.encryptedValue());
        env.setIv(encrypted.iv());
        env.setAuthTag(encrypted.authTag());

        EnvVariable saved = envVariableRepository.save(env);
        return new EnvKeyResponse(saved.getId(), saved.getKey(), saved.getUpdatedAt());
    }

    @Transactional(readOnly = true)
    public List<EnvKeyResponse> listEnvKeys(UUID appId, UUID userId) {
        findOwnedOrThrow(appId, userId);
        return envVariableRepository.findByApplicationIdOrderByKeyAsc(appId).stream()
            .map(e -> new EnvKeyResponse(e.getId(), e.getKey(), e.getUpdatedAt()))
            .toList();
    }

    @Transactional
    public void deleteEnvVariable(UUID appId, UUID userId, String rawKey) {
        findOwnedOrThrow(appId, userId);
        String key = sanitizer.sanitizeEnvKey(rawKey.trim());
        envVariableRepository.deleteByApplicationIdAndKey(appId, key);
    }

    @Transactional(readOnly = true)
    public Map<String, String> getDecryptedEnvMap(UUID appId) {
        List<EnvVariable> vars = envVariableRepository.findByApplicationIdOrderByKeyAsc(appId);
        Map<String, String> map = new LinkedHashMap<>();
        for (EnvVariable v : vars) {
            map.put(v.getKey(), cryptoService.decrypt(v.getEncryptedValue(), v.getIv(), v.getAuthTag()));
        }
        return map;
    }

    // 404 também para projeto de outra pessoa, para não revelar que ele existe.
    public Application findOwnedOrThrow(UUID appId, UUID userId) {
        return applicationRepository.findById(appId)
            .filter(app -> app.getOwner().getId().equals(userId))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Aplicação não encontrada."));
    }

    private int allocateAvailableExternalPort() {
        Set<Integer> usedPorts = new HashSet<>(applicationRepository.findAllAllocatedExternalPorts());
        for (int port = MIN_EXTERNAL_PORT; port <= MAX_EXTERNAL_PORT; port++) {
            if (!usedPorts.contains(port)) {
                return port;
            }
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Não há portas externas disponíveis no intervalo 4000-4020.");
    }

    private AppResponse toResponse(Application app) {
        return new AppResponse(
            app.getId(),
            app.getName(),
            app.getSlug(),
            app.getRepoOwner(),
            app.getRepoName(),
            app.getBranch(),
            app.getWorkflowFile(),
            app.getInternalPort(),
            app.getExternalPort(),
            app.getCreatedAt()
        );
    }
}
package br.com.terabits.backend_terabits.service;

import br.com.terabits.backend_terabits.domain.repository.UserRepository;
import br.com.terabits.backend_terabits.security.CryptoService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class GitHubRepositoryService {

    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 10;

    private final UserRepository userRepository;
    private final CryptoService cryptoService;
    private final RestClient restClient;

    public GitHubRepositoryService(UserRepository userRepository, CryptoService cryptoService,
                                   RestClient.Builder builder) {
        this.userRepository = userRepository;
        this.cryptoService = cryptoService;
        this.restClient = builder.baseUrl("https://api.github.com").build();
    }

    public record RepositoryResponse(String fullName, boolean isPrivate, String defaultBranch) {}

    /** Repositórios em que o usuário pode disparar um deploy (permissão de escrita, não arquivados). */
    public List<RepositoryResponse> listBuildable(UUID userId) {
        String stored = userRepository.findById(userId)
            .map(user -> user.getGithubAccessToken())
            .orElseThrow(this::reconnect);

        String[] parts = stored.split(":");
        String token = cryptoService.decrypt(parts[2], parts[0], parts[1]);

        List<RepositoryResponse> repositories = new ArrayList<>();
        try {
            for (int page = 1; page <= MAX_PAGES; page++) {
                JsonNode body = restClient.get()
                    .uri("/user/repos?per_page={size}&page={page}&sort=pushed", PAGE_SIZE, page)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .retrieve()
                    .body(JsonNode.class);

                if (body == null) {
                    break;
                }
                for (JsonNode repo : body) {
                    if (repo.path("permissions").path("push").asBoolean() && !repo.path("archived").asBoolean()) {
                        repositories.add(new RepositoryResponse(
                            repo.path("full_name").asText(),
                            repo.path("private").asBoolean(),
                            repo.path("default_branch").asText()
                        ));
                    }
                }
                if (body.size() < PAGE_SIZE) {
                    break;
                }
            }
        } catch (HttpClientErrorException.Unauthorized e) {
            throw reconnect();
        }
        return repositories;
    }

    // 409 e não 401: o front trata 401 como sessão expirada e desloga o usuário.
    private ResponseStatusException reconnect() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Entre com o GitHub para listar os repositórios.");
    }
}

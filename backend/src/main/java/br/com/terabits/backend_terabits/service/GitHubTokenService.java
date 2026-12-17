package br.com.terabits.backend_terabits.service;

import br.com.terabits.backend_terabits.domain.repository.UserRepository;
import br.com.terabits.backend_terabits.security.CryptoService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/** Token do GitHub de cada usuário, gravado cifrado no formato iv:authTag:valor. */
@Service
public class GitHubTokenService {

    private final UserRepository userRepository;
    private final CryptoService cryptoService;

    public GitHubTokenService(UserRepository userRepository, CryptoService cryptoService) {
        this.userRepository = userRepository;
        this.cryptoService = cryptoService;
    }

    public String tokenOf(UUID userId) {
        String stored = userRepository.findById(userId)
            .map(user -> user.getGithubAccessToken())
            .orElseThrow(GitHubTokenService::reconnect);
        String[] parts = stored.split(":");
        try {
            return cryptoService.decrypt(parts[2], parts[0], parts[1]);
        } catch (RuntimeException e) {
            throw reconnect();
        }
    }

    // 409 e não 401: o front trata 401 como sessão expirada e desloga o usuário.
    public static ResponseStatusException reconnect() {
        return new ResponseStatusException(HttpStatus.CONFLICT,
            "Entre com o GitHub (saia e entre de novo) para continuar.");
    }
}

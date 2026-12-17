package br.com.terabits.backend_terabits.service;

import br.com.terabits.backend_terabits.domain.entity.User;
import br.com.terabits.backend_terabits.domain.repository.UserRepository;
import br.com.terabits.backend_terabits.security.CryptoService;
import br.com.terabits.backend_terabits.security.JwtService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final CryptoService cryptoService;
    private final RestClient restClient = RestClient.create();

    @Value("${terabits.github.client-id:}")
    private String githubClientId;

    @Value("${terabits.github.client-secret:}")
    private String githubClientSecret;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService,
                       CryptoService cryptoService) {
        this.cryptoService = cryptoService;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    public record AuthResult(String token, UUID id, String name, String email, String role) {}

    @Transactional
    public AuthResult register(String name, String email, String password) {
        String normalizedEmail = email.trim().toLowerCase();
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail já registado.");
        }

        User user = new User();
        user.setName(name.trim());
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRole("DEVELOPER");

        User saved = userRepository.save(user);
        String token = jwtService.generateToken(saved.getId(), saved.getEmail(), saved.getRole());
        return new AuthResult(token, saved.getId(), saved.getName(), saved.getEmail(), saved.getRole());
    }

    @Transactional(readOnly = true)
    public AuthResult login(String email, String password) {
        String normalizedEmail = email.trim().toLowerCase();
        User user = userRepository.findByEmail(normalizedEmail)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Credenciais inválidas."));

        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Credenciais inválidas.");
        }

        String token = jwtService.generateToken(user.getId(), user.getEmail(), user.getRole());
        return new AuthResult(token, user.getId(), user.getName(), user.getEmail(), user.getRole());
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public AuthResult loginWithGithub(String code) {
        Map<String, Object> tokenResponse = restClient.post()
            .uri("https://github.com/login/oauth/access_token")
            .accept(MediaType.APPLICATION_JSON)
            .contentType(MediaType.APPLICATION_JSON)
            .body(Map.of(
                "client_id", githubClientId,
                "client_secret", githubClientSecret,
                "code", code
            ))
            .retrieve()
            .body(Map.class);

        if (tokenResponse == null || tokenResponse.get("access_token") == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Falha ao obter token do GitHub.");
        }

        String accessToken = (String) tokenResponse.get("access_token");

        Map<String, Object> githubUser = restClient.get()
            .uri("https://api.github.com/user")
            .header("Authorization", "Bearer " + accessToken)
            .accept(MediaType.APPLICATION_JSON)
            .retrieve()
            .body(Map.class);

        if (githubUser == null || githubUser.get("id") == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Falha ao obter perfil do GitHub.");
        }

        String login = (String) githubUser.get("login");
        String name = githubUser.get("name") != null ? (String) githubUser.get("name") : login;
        String email = (String) githubUser.get("email");

        if (email == null || email.isBlank()) {
                var emails = restClient.get()
                .uri("https://api.github.com/user/emails")
                .header("Authorization", "Bearer " + accessToken)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(List.class);

            if (emails != null) {
                for (Object item : emails) {
                    Map e = (Map) item;
                    if (Boolean.TRUE.equals(e.get("primary")) && Boolean.TRUE.equals(e.get("verified"))) {
                        email = (String) e.get("email");
                        break;
                    }
                }
            }
            if (email == null || email.isBlank()) {
                email = login + "@users.noreply.github.com";
            }
        }

        String normalizedEmail = email.trim().toLowerCase();
        String finalName = name;

        Long githubId = ((Number) githubUser.get("id")).longValue();

        User user = userRepository.findByGithubId(githubId)
            .or(() -> userRepository.findByEmail(normalizedEmail))
            .orElseGet(() -> {
                User newUser = new User();
                newUser.setName(finalName);
                newUser.setEmail(normalizedEmail);
                newUser.setPasswordHash(passwordEncoder.encode(UUID.randomUUID().toString()));
                newUser.setRole("DEVELOPER");
                return newUser;
            });

        // O token é guardado cifrado, no formato iv:authTag:valor
        CryptoService.EncryptedPayload encrypted = cryptoService.encrypt(accessToken);
        user.setGithubId(githubId);
        user.setGithubUsername(login);
        user.setGithubAccessToken(String.join(":", encrypted.iv(), encrypted.authTag(), encrypted.encryptedValue()));
        user = userRepository.save(user);

        String token = jwtService.generateToken(user.getId(), user.getEmail(), user.getRole());
        return new AuthResult(token, user.getId(), user.getName(), user.getEmail(), user.getRole());
    }

    @Transactional(readOnly = true)
    public User getById(UUID userId) {
        return userRepository.findById(userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Utilizador não encontrado."));
    }
}
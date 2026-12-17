package br.com.terabits.backend_terabits.api.controller;

import br.com.terabits.backend_terabits.domain.entity.User;
import br.com.terabits.backend_terabits.service.AuthService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    public record LoginRequest(String email, String password) {}
    public record RegisterRequest(String name, String email, String password) {}
    public record UserResponse(UUID id, String name, String email, String role) {}

    @PostMapping("/login")
    public AuthService.AuthResult login(@RequestBody LoginRequest request) {
        return authService.login(request.email(), request.password());
    }

    @PostMapping("/register")
    @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.CREATED)
    public AuthService.AuthResult register(@RequestBody RegisterRequest request) {
        return authService.register(request.name(), request.email(), request.password());
    }

    @GetMapping("/me")
    public UserResponse me(Authentication authentication) {
        if (authentication == null || authentication.getPrincipal() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Não autenticado.");
        }
        UUID userId = UUID.fromString(authentication.getPrincipal().toString());
        User user = authService.getById(userId);
        return new UserResponse(user.getId(), user.getName(), user.getEmail(), user.getRole());
    }
}
package br.com.terabits.backend_terabits.api.controller;

import br.com.terabits.backend_terabits.service.AuthService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;

@RestController
public class OAuthRedirectController {

    private final AuthService authService;

    @Value("${terabits.github.client-id:}")
    private String githubClientId;

    @Value("${terabits.github.redirect-uri:http://localhost:8080/login/oauth2/code/github}")
    private String githubRedirectUri;

    @Value("${terabits.frontend-url:http://localhost:5173}")
    private String frontendUrl;

    public OAuthRedirectController(AuthService authService) {
        this.authService = authService;
    }

    @GetMapping("/oauth2/authorization/github")
    public void redirectToGithub(HttpServletResponse response) throws IOException {
        String githubAuthorizeUrl = UriComponentsBuilder
            .fromUriString("https://github.com/login/oauth/authorize")
            .queryParam("client_id", githubClientId)
            .queryParam("redirect_uri", githubRedirectUri)
            .queryParam("scope", "read:user,user:email,repo,workflow")
            .build()
            .toUriString();

        response.sendRedirect(githubAuthorizeUrl);
    }

    @GetMapping("/login/oauth2/code/github")
    public void handleGithubCallback(
        @RequestParam(required = false) String code,
        HttpServletResponse response
    ) throws IOException {
        if (code == null || code.isBlank()) {
            response.sendRedirect(frontendUrl + "/login?error=github");
            return;
        }

        try {
            AuthService.AuthResult result = authService.loginWithGithub(code);
            String targetUrl = UriComponentsBuilder
                .fromUriString(frontendUrl + "/auth/callback")
                .queryParam("token", result.token())
                .build()
                .toUriString();

            response.sendRedirect(targetUrl);
        } catch (Exception e) {
            response.sendRedirect(frontendUrl + "/login?error=github");
        }
    }
}
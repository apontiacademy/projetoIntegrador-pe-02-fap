package br.com.terabits.backend_terabits.api.controller;

import br.com.terabits.backend_terabits.service.GitHubRepositoryService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
public class GitHubRepositoryController {

    private final GitHubRepositoryService service;

    public GitHubRepositoryController(GitHubRepositoryService service) {
        this.service = service;
    }

    @GetMapping("/api/github/repositories")
    public List<GitHubRepositoryService.RepositoryResponse> list(Authentication authentication) {
        return service.listBuildable(UUID.fromString(authentication.getPrincipal().toString()));
    }
}

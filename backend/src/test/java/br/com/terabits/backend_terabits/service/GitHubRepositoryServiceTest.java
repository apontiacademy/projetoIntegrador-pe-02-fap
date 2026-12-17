package br.com.terabits.backend_terabits.service;

import br.com.terabits.backend_terabits.domain.entity.User;
import br.com.terabits.backend_terabits.domain.repository.UserRepository;
import br.com.terabits.backend_terabits.security.CryptoService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class GitHubRepositoryServiceTest {

    private final UserRepository users = mock(UserRepository.class);
    private final CryptoService crypto = new CryptoService("ab".repeat(32));
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer github = MockRestServiceServer.bindTo(builder).build();
    private final GitHubRepositoryService service = new GitHubRepositoryService(new GitHubTokenService(users, crypto), builder);
    private final UUID userId = UUID.randomUUID();

    @Test
    void listaSomenteRepositoriosComEscritaENaoArquivados() {
        CryptoService.EncryptedPayload p = crypto.encrypt("token-de-teste");
        User user = new User();
        user.setGithubAccessToken(p.iv() + ":" + p.authTag() + ":" + p.encryptedValue());
        when(users.findById(userId)).thenReturn(Optional.of(user));
        github.expect(header("Authorization", "Bearer token-de-teste")).andRespond(withSuccess("""
            [{"full_name":"a/ok","private":true,"default_branch":"develop","archived":false,"permissions":{"push":true}},
             {"full_name":"a/leitura","archived":false,"permissions":{"push":false}},
             {"full_name":"a/arquivado","archived":true,"permissions":{"push":true}}]
            """, MediaType.APPLICATION_JSON));

        var result = service.listBuildable(userId);

        assertEquals(1, result.size());
        assertEquals(new GitHubRepositoryService.RepositoryResponse("a/ok", true, "develop"), result.get(0));
        github.verify();
    }

    @Test
    void contaSemGitHubPedeConexao() {
        when(users.findById(userId)).thenReturn(Optional.of(new User()));

        var error = assertThrows(ResponseStatusException.class, () -> service.listBuildable(userId));

        assertEquals(409, error.getStatusCode().value());
    }
}

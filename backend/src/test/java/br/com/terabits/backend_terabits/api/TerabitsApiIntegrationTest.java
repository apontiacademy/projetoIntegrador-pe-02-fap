package br.com.terabits.backend_terabits.api;

import br.com.terabits.backend_terabits.domain.entity.EnvVariable;
import br.com.terabits.backend_terabits.domain.repository.EnvVariableRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TerabitsApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EnvVariableRepository envVariableRepository;

    @Value("${terabits.github.webhook-secret}")
    private String webhookSecret;

    @Test
    void deveBloquearAcessoSemTokenJwt() throws Exception {
        mockMvc.perform(get("/api/applications"))
            .andExpect(status().isForbidden());
    }

    @Test
    void deveExecutarFluxoCompletoAuthAplicacaoCofreEWebhook() throws Exception {
        String emailUnico = "teste-" + UUID.randomUUID().toString().substring(0, 8) + "@terabits.com";

        // 1. Registo de utilizador
        String registerBody = """
            {
              "name": "Paulo Teste",
              "email": "%s",
              "password": "SenhaForte123!"
            }
            """.formatted(emailUnico);

        MvcResult regResult = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(registerBody))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.token").isNotEmpty())
            .andExpect(jsonPath("$.email").value(emailUnico))
            .andReturn();

        JsonNode regJson = objectMapper.readTree(regResult.getResponse().getContentAsString());
        String token = regJson.get("token").asText();

        // 2. Consulta /api/auth/me
        mockMvc.perform(get("/api/auth/me")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value(emailUnico));

        // 3. Criação de aplicação com alocação automática de porta (4000-4020)
        String slugUnico = "app-test-" + UUID.randomUUID().toString().substring(0, 6);
        String appBody = """
            {
              "name": "App Teste Integracao",
              "slug": "%s",
              "repoOwner": "paulocarlosfilho",
              "repoName": "repo-teste",
              "internalPort": 8080
            }
            """.formatted(slugUnico);

        MvcResult appResult = mockMvc.perform(post("/api/applications")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(appBody))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.slug").value(slugUnico))
            .andExpect(jsonPath("$.externalPort").isNumber())
            .andReturn();

        JsonNode appJson = objectMapper.readTree(appResult.getResponse().getContentAsString());
        UUID appId = UUID.fromString(appJson.get("id").asText());
        int externalPort = appJson.get("externalPort").asInt();
        assertTrue(externalPort >= 4000 && externalPort <= 4020);

        // 4. Guardar variável de ambiente e confirmar cifragem AES-256-GCM no banco
        String envBody = """
            {
              "key": "DB_PASSWORD",
              "value": "segredo-ultra-confidencial"
            }
            """;

        mockMvc.perform(put("/api/applications/" + appId + "/env")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(envBody))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.key").value("DB_PASSWORD"));

        // GET /env deve listar apenas a chave, nunca o valor
        mockMvc.perform(get("/api/applications/" + appId + "/env")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].key").value("DB_PASSWORD"))
            .andExpect(jsonPath("$[0].value").doesNotExist());

        // No banco de dados o valor tem de estar cifrado
        List<EnvVariable> savedVars = envVariableRepository.findByApplicationIdOrderByKeyAsc(appId);
        assertEquals(1, savedVars.size());
        assertNotEquals("segredo-ultra-confidencial", savedVars.get(0).getEncryptedValue());

        // 5. Webhook GitHub: rejeitar assinatura inválida
        String webhookPayload = """
            {
              "action": "completed",
              "workflow_run": {
                "id": 888777,
                "head_branch": "main",
                "head_sha": "abcdef123456",
                "conclusion": "failure"
              },
              "repository": {
                "name": "repo-teste",
                "owner": { "login": "paulocarlosfilho" }
              }
            }
            """;

        mockMvc.perform(post("/api/webhooks/github")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-GitHub-Event", "workflow_run")
                .header("X-Hub-Signature-256", "sha256=assinatura-falsa")
                .content(webhookPayload))
            .andExpect(status().isUnauthorized());

        // 6. Webhook GitHub: aceitar assinatura HMAC válida e registar deploy com ERROR
        String validSig = signHmac(webhookPayload, webhookSecret);
        mockMvc.perform(post("/api/webhooks/github")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-GitHub-Event", "workflow_run")
                .header("X-Hub-Signature-256", validSig)
                .content(webhookPayload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.processed").value(true));

        mockMvc.perform(get("/api/applications/" + appId + "/deployments")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].status").value("ERROR"));
    }

    private String signHmac(String payload, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] hash = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        return "sha256=" + HexFormat.of().formatHex(hash);
    }
}
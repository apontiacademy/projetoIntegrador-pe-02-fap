package br.com.terabits.backend_terabits.api;

import br.com.terabits.backend_terabits.domain.entity.EnvVariable;
import br.com.terabits.backend_terabits.domain.repository.EnvVariableRepository;
import br.com.terabits.backend_terabits.infrastructure.vps.VpsSshService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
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

@SpringBootTest(properties = "terabits.public-url-file=target/sem-tunel")
@AutoConfigureMockMvc
@Transactional
class TerabitsApiIntegrationTest {

    @MockitoBean
    private VpsSshService vps;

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

    @Test
    void projetoDeOutroUsuarioNaoPodeSerVistoNemAlterado() throws Exception {
        String dono = registrar();
        String outro = registrar();
        String slug = "dono-" + UUID.randomUUID().toString().substring(0, 6);
        String body = """
            {"name":"Privado","slug":"%s","repoOwner":"alguem","repoName":"repo","internalPort":80}
            """.formatted(slug);
        MvcResult criado = mockMvc.perform(post("/api/applications").header("Authorization", dono)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.workflowFile").value("deployment.yml"))
            .andReturn();
        String url = "/api/applications/" + objectMapper.readTree(criado.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(get("/api/applications").header("Authorization", outro))
            .andExpect(jsonPath("$").isEmpty());
        for (var request : List.of(get(url), get(url + "/env"), get(url + "/deployments"), get(url + "/logs"),
                post(url + "/deployments"), delete(url),
                put(url + "/env").contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"A\",\"value\":\"b\"}"),
                put(url).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"x\",\"branch\":\"main\",\"workflowFile\":\"a.yml\",\"internalPort\":80}"))) {
            mockMvc.perform(request.header("Authorization", outro)).andExpect(status().isNotFound());
        }

        // Sem URL pública o deploy falha na hora, em vez de ficar em fila.
        mockMvc.perform(post(url + "/deployments").header("Authorization", dono))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.status").value("ERROR"))
            .andExpect(jsonPath("$.errorMessage").isNotEmpty());

        // O dono exclui o projeto mesmo com histórico de deploys.
        mockMvc.perform(delete(url).header("Authorization", dono)).andExpect(status().isNoContent());
        mockMvc.perform(get(url).header("Authorization", dono)).andExpect(status().isNotFound());
    }

    private String registrar() throws Exception {
        String body = """
            {"name":"Teste","email":"%s@terabits.com","password":"SenhaForte123!"}
            """.formatted(UUID.randomUUID());
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn();
        return "Bearer " + objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    private String signHmac(String payload, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] hash = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        return "sha256=" + HexFormat.of().formatHex(hash);
    }
}
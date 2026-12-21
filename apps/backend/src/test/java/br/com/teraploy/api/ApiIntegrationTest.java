package br.com.teraploy.api;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.net.URI;
import java.net.http.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "teraploy.bootstrap=true",
            "BOOTSTRAP_ADMIN_EMAIL=admin@example.test",
            "BOOTSTRAP_ADMIN_PASSWORD=senha-admin-de-teste",
            "MFA_EMAIL_FROM=auth@example.test",
            "INVITE_FROM=",
            "spring.mail.host=localhost",
            "teraploy.origin=http://localhost:5173",
            "teraploy.local-http=true"
        })
@EnabledIfEnvironmentVariable(named = "TERAPLOY_TEST_JDBC_URL", matches = "jdbc:postgresql:.+")
class ApiIntegrationTest {
    static final String ORIGIN = "http://localhost:5173";
    static final String SCHEMA = "teraploy_e2e_" + UUID.randomUUID().toString().replace("-", "");
    static final String DIGEST = "sha256:" + "a".repeat(64);
    @LocalServerPort int port;
    @Autowired ObjectMapper mapper;
    @Autowired Db db;
    @Autowired PasswordEncoder passwords;
    @MockitoSpyBean GitHubClient github;
    @MockitoBean GitHubRuntime githubPreflight;
    @MockitoSpyBean GitLabClient gitlab;
    @MockitoBean JavaMailSender mail;
    @MockitoBean SshPublisher sshPublisher;
    @Autowired ExpirationCleanup expiration;
    @Autowired DeploymentWorker worker;
    @Autowired InvitationDelivery invitationDelivery;
    final HttpClient http = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        String url = System.getenv("TERAPLOY_TEST_JDBC_URL");
        properties.add(
                "spring.datasource.url",
                () -> url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA);
        properties.add(
                "spring.datasource.username",
                () -> System.getenv().getOrDefault("TERAPLOY_TEST_DB_USER", "teraploy"));
        properties.add(
                "spring.datasource.password",
                () -> System.getenv().getOrDefault("TERAPLOY_TEST_DB_PASSWORD", "teraploy_local"));
        properties.add("spring.flyway.schemas", () -> SCHEMA);
        properties.add("teraploy.signing-key", () -> HexFormat.of().formatHex(Crypto.random(32)));
        properties.add(
                "teraploy.encryption-key", () -> HexFormat.of().formatHex(Crypto.random(32)));
    }

    @AfterAll
    static void cleanup(@Autowired Db db) {
        db.update("drop schema if exists " + SCHEMA + " cascade");
    }

    @Test
    void testsIdentityIsolationAndOperations() throws Exception {
        var admin = new Browser();
        var outsider = new Browser();
        var dev = new Browser();
        var viewer = new Browser();
        var root = Map.of("email", "admin@example.test", "password", "senha-admin-de-teste");

        admin.call(403, "POST", "/auth/login", root);
        admin.context();
        admin.callWith(
                403, "POST", "/auth/login", root, Map.of("Origin", "https://invalid.example.test"));
        admin.call(
                401,
                "POST",
                "/auth/login",
                Map.of("email", "admin@example.test", "password", "incorreta"));
        var mfa = admin.call(200, "POST", "/auth/login", root).body;
        assertEquals("mfa", mfa.get("step").asText());
        admin.call(401, "GET", "/auth/me", null);
        admin.context();
        String challenge = mfa.get("challenge").asText();
        String code = setupCode(admin, challenge);
        var confirmed =
                admin.call(
                        200,
                        "POST",
                        "/auth/mfa/confirm",
                        Map.of("challenge", challenge, "code", code));
        assertEquals(8, confirmed.body.get("recoveryCodes").size());
        assertTrue(
                confirmed.response.headers().allValues("Set-Cookie").stream()
                        .anyMatch(
                                value ->
                                        value.startsWith("teraploy_session=")
                                                && value.contains("HttpOnly")
                                                && value.contains("SameSite=Lax")));
        admin.context();
        admin.call(401, "POST", "/auth/mfa/confirm", Map.of("challenge", challenge, "code", code));
        String aid = admin.call(200, "GET", "/auth/me", null).body.get("user").get("id").asText();
        admin.call(409, "PATCH", "/admin/users/" + aid, Map.of("active", false));

        String team =
                admin.call(201, "POST", "/teams", Map.of("name", "Verde")).body.get("id").asText();
        String another =
                admin.call(201, "POST", "/teams", Map.of("name", "Amarela"))
                        .body
                        .get("id")
                        .asText();
        String devId = invite(admin, dev, team, "dev@example.test", "DEVELOPER");
        var legacy = new Browser();
        String oldSession = Crypto.token();
        db.update(
                "insert into session(hash,user_id,mfa,expires_at) values (?,?,false,now()+interval '1 hour')",
                Crypto.digest(oldSession),
                devId);
        legacy.cookies.put("teraploy_session", oldSession);
        legacy.call(401, "GET", "/auth/me", null);
        var expired = new Browser();
        String expiredSession = Crypto.token();
        db.update(
                "insert into session(hash,user_id,mfa,expires_at) values (?,?,true,now()-interval '1 second')",
                Crypto.digest(expiredSession), devId);
        expired.cookies.put("teraploy_session", expiredSession);
        assertProblem(expired.call(401, "GET", "/auth/me", null), "UNAUTHENTICATED");
        String viewerId = invite(admin, viewer, team, "viewer@example.test", "VIEWER");
        invite(admin, outsider, another, "outside@example.test", "VIEWER");
        var lead = new Browser();
        String leadId = invite(admin, lead, team, "lead@example.test", "DEVELOPER");
        String leadMember = "/teams/" + team + "/members/" + leadId;
        String viewerMember = "/teams/" + team + "/members/" + viewerId;
        admin.call(
                200,
                "PUT",
                leadMember,
                Map.of("role", "DEVELOPER", "capabilities", List.of("deploy.run")));
        admin.call(
                200,
                "PATCH",
                "/admin" + leadMember,
                Map.of("leader", true, "delegation", List.of("deploy.run")));
        lead.call(401, "GET", "/auth/me", null);
        var leadLogin =
                lead.call(
                                200,
                                "POST",
                                "/auth/login",
                                Map.of(
                                        "email",
                                        "lead@example.test",
                                        "password",
                                        "senha-de-usuario-teste"))
                        .body;
        assertEquals("mfa", leadLogin.get("step").asText());
        assertFalse(leadLogin.get("setupRequired").asBoolean());
        lead.context();
        String leadChallenge = leadLogin.get("challenge").asText();
        lead.call(
                200,
                "POST",
                "/auth/mfa/verify",
                Map.of("challenge", leadChallenge, "code", lead.recoveryCode));
        lead.context();
        lead.call(
                403,
                "PUT",
                leadMember,
                Map.of("role", "DEVELOPER", "capabilities", List.of("deploy.run")));
        lead.call(
                403,
                "PUT",
                viewerMember,
                Map.of("role", "DEVELOPER", "capabilities", List.of("secrets.write")));
        lead.call(
                404, "PUT", "/teams/" + another + "/members/" + viewerId, Map.of("role", "VIEWER"));
        lead.call(
                200,
                "PUT",
                viewerMember,
                Map.of("role", "DEVELOPER", "capabilities", List.of("deploy.run")));
        lead.call(200, "PUT", viewerMember, Map.of("role", "VIEWER"));
        admin.call(200, "PATCH", "/admin" + leadMember,
                Map.of("leader", true, "delegation", List.of()));
        var beforeReduction = db.one("select capabilities from membership where team_id=? and user_id=?",
                team, viewerId);
        lead.call(403, "PUT", viewerMember,
                Map.of("role", "DEVELOPER", "capabilities", List.of("deploy.run")));
        assertEquals(beforeReduction, db.one("select capabilities from membership where team_id=? and user_id=?",
                team, viewerId));
        admin.call(
                201,
                "POST",
                "/admin/approved-repos",
                Map.of(
                        "repositoryId",
                        42,
                        "installationId",
                        "13",
                        "fullName",
                        "org/app",
                        "workflowFile",
                        "deploy.yml",
                        "branches",
                        List.of("main"),
                        "image",
                        "ghcr.io/org/app"));
        String repoPath = "/admin/teams/" + team + "/repos/42";
        admin.call(204, "PUT", repoPath, null);
        var payload =
                Map.of(
                        "teamId",
                        team,
                        "repositoryId",
                        42,
                        "name",
                        "API Verde",
                        "branch",
                        "main",
                        "workflowFile",
                        "deploy.yml",
                        "internalPort",
                        8080,
                        "healthPath",
                        "/actuator/health",
                        "initialEnv",
                        List.of(Map.of("key", "LABEL", "value", "segredo-inicial")));
        var createHeaders = Map.of("Idempotency-Key", Api.newId());
        dev.callWith(403, "POST", "/projects", payload, createHeaders);
        admin.call(
                200,
                "PUT",
                "/teams/" + team + "/members/" + devId,
                Map.of(
                        "role",
                        "DEVELOPER",
                        "capabilities",
                        List.of("project.write", "secrets.write", "deploy.run")));
        assertEquals(
                1,
                dev.call(200, "GET", "/github/repositories?teamId=" + team, null)
                        .body
                        .get("items")
                        .size());
        var replayA =
                CompletableFuture.supplyAsync(
                        () -> dev.callWith(201, "POST", "/projects", payload, createHeaders));
        var replayB =
                CompletableFuture.supplyAsync(
                        () -> dev.callWith(201, "POST", "/projects", payload, createHeaders));
        String project = replayA.join().body.get("id").asText();
        assertEquals(project, replayB.join().body.get("id").asText());
        assertEquals(
                1, dev.call(200, "GET", "/projects?teamId=" + team, null).body.get("items").size());
        String path = "/projects/" + project;
        assertProblem(outsider.call(404, "GET", path, null), "NOT_FOUND");
        viewer.call(200, "GET", path, null);
        assertProblem(viewer.call(403, "GET", path + "/env", null), "FORBIDDEN");
        dev.call(428, "PUT", path + "/env/LABEL", Map.of("value", "alterado"));
        var changed =
                dev.callWith(
                        204,
                        "PUT",
                        path + "/env/LABEL",
                        Map.of("value", "alterado"),
                        Map.of("If-Match", "\"1\""));
        assertEquals("\"2\"", changed.response.headers().firstValue("ETag").orElseThrow());
        assertProblem(
                dev.callWith(412, "PATCH", path, Map.of("name", "Outro"), Map.of("If-Match", "\"1\"")),
                "STALE_REVISION");
        var env = dev.call(200, "GET", path + "/env", null).body;
        assertFalse(env.toString().contains("alterado"));
        var saved = db.one("select ciphertext from env_variable where project_id=?", project);
        assertFalse(saved.get("ciphertext").toString().contains("alterado"));

        var jobsBeforePreflight = db.one("select count(*) as total from job");
        doThrow(GitHubClient.reconnect()).doNothing().when(githubPreflight)
                .checkAccess(eq(devId), eq(42), anyString());
        var deployHeaders = headers(null);
        assertProblem(dev.callWith(409, "POST", path + "/deployments", Map.of(), deployHeaders),
                "GITHUB_RECONNECT");
        assertEquals(jobsBeforePreflight, db.one("select count(*) as total from job"));
        var deployment =
                dev.callWith(202, "POST", path + "/deployments", Map.of(), deployHeaders).body;
        String operation = deployment.get("id").asText();
        assertEquals(operation, dev.callWith(202, "POST", path + "/deployments", Map.of(), deployHeaders)
                .body.path("id").asText());
        verify(githubPreflight, times(2)).checkAccess(eq(devId), eq(42), anyString());
        assertEquals("QUEUED", deployment.get("status").asText());
        String statusUrl = deployment.get("statusUrl").asText();
        assertEquals(Api.PREFIX + path + "/operations/" + operation, statusUrl);
        String statusPath = statusUrl.substring(Api.PREFIX.length());
        var queued = dev.call(200, "GET", statusPath, null).body;
        assertEquals(operation, queued.get("id").asText());
        assertEquals(project, queued.get("projectId").asText());
        assertEquals("dev@example.test", queued.path("actorName").asText());
        assertEquals(1, queued.get("operationNumber").asLong());
        assertEquals("QUEUED", queued.get("status").asText());
        assertFalse(queued.get("active").asBoolean());
        assertProblem(outsider.call(404, "GET", statusPath, null), "NOT_FOUND");
        var queuedBeforeDenied = db.one("select count(*) as total from job");
        String validCsrf = dev.csrf;
        dev.csrf = null;
        try {
            assertProblem(dev.callWith(403, "POST", path + "/deployments", Map.of(), headers(null)),
                    "CSRF_INVALID");
        } finally {
            dev.csrf = validCsrf;
        }
        assertProblem(
                viewer.callWith(403, "POST", path + "/deployments", Map.of(), headers(null)),
                "FORBIDDEN");
        assertProblem(
                outsider.callWith(404, "POST", path + "/deployments", Map.of(), headers(null)),
                "NOT_FOUND");
        assertEquals(queuedBeforeDenied, db.one("select count(*) as total from job"));
        assertProblem(
                dev.callWith(409, "POST", path + "/deployments", Map.of(), headers(null)),
                "OPERATION_ACTIVE");
        outsider.call(404, "GET", path + "/deployments/" + operation, null);
        var adapter =
                new RuntimeAdapter() {
                    public Evidence execute(
                            Request request,
                            Runnable authorize,
                            Runnable renew,
                            Supplier<Map<String, String>> environment) {
                        authorize.run();
                        renew.run();
                        if ("DELETE".equals(request.type())) return new Removed();
                        assertEquals("alterado", environment.get().get("LABEL"));
                        return new Published(DIGEST, "b".repeat(40), "integration");
                    }

                    public Evidence inspect(Request request) {
                        return new Unknown();
                    }
                };
        assertTrue(worker.tick(adapter));
        var completed = dev.call(200, "GET", statusPath, null).body;
        assertEquals(operation, completed.get("id").asText());
        assertEquals("SUCCEEDED", completed.get("status").asText());
        assertEquals(DIGEST, completed.get("digest").asText());
        assertTrue(completed.get("active").asBoolean());
        String activeContainer = "c".repeat(64);
        db.update("update operation set container_id=? where id=?", activeContainer, operation);
        when(sshPublisher.logs(project, operation, activeContainer, 100, List.of("LABEL")))
                .thenReturn(new SshPublisher.RemoteLogs("linha de teste", true, false),
                        new SshPublisher.RemoteLogs("Contêiner parado.", false, true), null);
        var logResponse = admin.call(200, "GET", path + "/logs?tail=100", null);
        assertEquals("no-store", logResponse.response.headers().firstValue("Cache-Control").orElseThrow());
        var logs = logResponse.body;
        assertEquals("ACTIVE", logs.path("runtime").asText());
        assertEquals("linha de teste", logs.path("text").asText());
        assertTrue(logs.path("truncated").asBoolean());
        outsider.call(404, "GET", path + "/logs?tail=100", null);
        viewer.call(403, "GET", path + "/logs?tail=100", null);
        admin.call(400, "GET", path + "/logs?tail=101", null);
        verify(sshPublisher, times(1)).logs(project, operation, activeContainer, 100, List.of("LABEL"));
        assertEquals("INACTIVE", admin.call(200, "GET", path + "/logs?tail=100", null)
                .body.path("runtime").asText());
        assertProblem(admin.call(503, "GET", path + "/logs?tail=100", null), "EXECUTOR_UNAVAILABLE");
        assertTrue(
                admin.call(200, "GET", path + "/deployments/" + operation, null)
                        .body
                        .get("active")
                        .asBoolean());
        String rollbackPath = path + "/deployments/" + operation + "/rollback";
        var rollbackHeaders = headers("\"2\"");
        var jobsBeforeRollback = db.one("select count(*) as total from job");
        doThrow(GitHubClient.reconnect()).doNothing().when(githubPreflight)
                .checkAccess(eq(aid), eq(42), anyString());
        assertProblem(admin.callWith(409, "POST", rollbackPath, Map.of(), rollbackHeaders),
                "GITHUB_RECONNECT");
        assertEquals(jobsBeforeRollback, db.one("select count(*) as total from job"));
        var rolled =
                admin.callWith(
                                202,
                                "POST",
                                rollbackPath,
                                Map.of(),
                                rollbackHeaders)
                        .body;
        assertTrue(worker.tick(adapter));
        assertEquals(
                rolled.get("id"),
                admin.call(200, "GET", path, null).body.get("activeDeployment").get("id"));
        var restored = admin.call(200, "GET", path, null).body.path("activeDeployment");
        assertEquals(1, restored.path("operationNumber").asLong());
        assertEquals(operation, restored.path("sourceId").asText());
        assertEquals(8080, restored.path("internalPort").asInt());
        assertEquals("/actuator/health", restored.path("healthPath").asText());
        assertFalse(restored.has("config"));
        db.update("update app_user set display_name=? where id=?", "Pessoa desenvolvedora", devId);
        assertEquals("Pessoa desenvolvedora", viewer.call(200, "GET",
                path + "/deployments/" + operation, null).body.path("actorName").asText());
        assertFalse(
                admin.call(200, "GET", path + "/deployments/" + operation, null)
                        .body
                        .get("active")
                        .asBoolean());

        var interrupted =
                dev.callWith(202, "POST", path + "/deployments", Map.of(), headers(null))
                        .body
                        .get("id")
                        .asText();
        var interruptedAdapter =
                new RuntimeAdapter() {
                    int executionCount;

                    public Evidence execute(
                            Request request,
                            Runnable authorize,
                            Runnable renew,
                            Supplier<Map<String, String>> environment) {
                        executionCount++;
                        throw new IllegalStateException("Perda simulada de resposta do executor.");
                    }

                    public Evidence inspect(Request request) {
                        return new NoChange("EFFECT_NOT_APPLIED");
                    }
                };
        assertTrue(worker.tick(interruptedAdapter));
        assertEquals(
                "RECONCILING",
                admin.call(200, "GET", path + "/deployments/" + interrupted, null)
                        .body
                        .get("status")
                        .asText());
        resume(interruptedAdapter, interrupted);
        assertEquals(1, interruptedAdapter.executionCount);
        assertEquals(
                "FAILED",
                admin.call(200, "GET", path + "/deployments/" + interrupted, null)
                        .body
                        .get("status")
                        .asText());
        var numbered = admin.call(200, "GET", path + "/deployments?limit=2", null).body.path("items");
        assertEquals(interrupted, numbered.path(0).path("id").asText());
        assertEquals(2, numbered.path(0).path("operationNumber").asLong());
        assertEquals(rolled.get("id"), numbered.path(1).path("id"));
        assertEquals(1, numbered.path(1).path("operationNumber").asLong());
        assertEquals(
                rolled.get("id"),
                admin.call(200, "GET", path, null).body.get("activeDeployment").get("id"));

        verifyFailedStagingAndLostReceipt(dev, path, rolled.get("id").asText());

        var denied =
                dev.callWith(202, "POST", path + "/deployments", Map.of(), headers(null))
                        .body
                        .get("id")
                        .asText();
        admin.call(204, "DELETE", repoPath, null);
        var forbiddenRuntime = mock(RuntimeAdapter.class);
        assertTrue(worker.tick(forbiddenRuntime));
        verifyNoInteractions(forbiddenRuntime);
        assertEquals(
                "AUTHORIZATION_REVOKED",
                admin.call(200, "GET", path + "/deployments/" + denied, null)
                        .body
                        .get("errorCode")
                        .asText());
        assertEquals("INACTIVE", admin.call(200, "GET", path + "/logs", null)
                .body.path("runtime").asText());
        var deletion = admin.callWith(202, "DELETE", path, null, headers("\"3\"")).body;
        String deletionPath = deletion.get("statusUrl").asText().substring(Api.PREFIX.length());
        var removal = mock(RuntimeAdapter.class, CALLS_REAL_METHODS);
        doReturn(new RuntimeAdapter.Unknown()).when(removal).execute(any(), any(), any(), any());
        doReturn(new RuntimeAdapter.Removed()).when(removal).inspect(any());
        assertTrue(worker.tick(removal));
        assertEquals("RECONCILING", admin.call(200, "GET", deletionPath, null).body.path("status").asText());
        admin.call(200, "GET", path, null);
        resume(removal, deletion.path("id").asText());
        verify(removal, times(1)).execute(any(), any(), any(), any());
        admin.call(404, "GET", path, null);
        assertEquals(
                "SUCCEEDED",
                admin.call(200, "GET", deletionPath, null).body.get("status").asText());
        assertNull(db.one("select key from env_variable where project_id=?", project));
        assertEquals(
                false,
                db.one(
                                "select jsonb_exists(config,'env') as has_env from operation where"
                                        + " id=?",
                                operation)
                        .get("hasEnv"));

        String reset =
                admin.call(201, "POST", "/admin/users/" + devId + "/password-reset", null)
                        .body
                        .get("token")
                        .asText();
        var resetBody = Map.of("token", reset, "password", "nova-senha-de-teste");
        dev.call(204, "POST", "/auth/password-reset/confirm", resetBody);
        dev.call(401, "POST", "/auth/password-reset/confirm", resetBody);
        dev.call(401, "GET", "/auth/me", null);
        validateInvitationResendAndSmtpFailure(admin, team);
        githubFlow(admin, team, another, aid, root.get("password"), confirmed.body.get("recoveryCodes"));
        admin.call(204, "POST", "/auth/logout", null);
        admin.call(401, "GET", "/auth/me", null);
    }

    @Test
    void verifiedEmailIsAnAlternativeSecondFactorBeforeTotpEnrollment() {
        var user = new Browser();
        String uid = Api.newId();
        String address = "mfa-email@example.test";
        String password = "senha-de-teste-email";
        db.update(
                "insert into app_user(id,email,password_hash,email_verified) values (?,?,?,true)",
                uid,
                address,
                passwords.encode(password));
        user.context();
        var login = user.call(
                        200, "POST", "/auth/login", Map.of("email", address, "password", password))
                .body;
        assertEquals("mfa", login.path("step").asText());
        assertTrue(login.path("emailAvailable").asBoolean());
        user.call(401, "GET", "/auth/me", null);
        user.context();
        var challenge = login.path("challenge").asText();
        user.call(204, "POST", "/auth/mfa/email/send", Map.of("challenge", challenge));
        user.call(429, "POST", "/auth/mfa/email/send", Map.of("challenge", challenge));
        db.update(
                "update challenge set email_sent_at=now()-interval '31 seconds' where hash=?",
                Crypto.digest(challenge));
        user.call(204, "POST", "/auth/mfa/email/send", Map.of("challenge", challenge));
        var delivery = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail, times(2)).send(delivery.capture());
        var sent = delivery.getAllValues();
        assertArrayEquals(new String[] {address}, sent.getLast().getTo());
        String oldCode = sent.getFirst().getText().split("\n")[0].substring("Código de verificação: ".length());
        String code = sent.getLast().getText().split("\n")[0].substring("Código de verificação: ".length());
        assertNotEquals(code, oldCode);
        assertNotEquals(
                code,
                db.one("select email_code_hash from challenge where hash=?", Crypto.digest(challenge))
                        .get("emailCodeHash"));
        user.call(
                401,
                "POST",
                "/auth/mfa/email/verify",
                Map.of("challenge", challenge, "code", oldCode));
        user.call(401, "GET", "/auth/me", null);
        user.call(
                200, "POST", "/auth/mfa/email/verify", Map.of("challenge", challenge, "code", code));
        assertEquals(uid, user.call(200, "GET", "/auth/me", null).body.path("user").path("id").asText());
        user.context();
        user.call(
                401, "POST", "/auth/mfa/email/verify", Map.of("challenge", challenge, "code", code));
        var credentials = Map.of("email", address, "password", password);
        String totpChallenge =
                user.call(200, "POST", "/auth/login", credentials).body.path("challenge").asText();
        user.context();
        user.call(
                200, "POST", "/auth/mfa/confirm",
                Map.of("challenge", totpChallenge, "code", setupCode(user, totpChallenge)));
        user.context();
        var totpLogin = user.call(200, "POST", "/auth/login", credentials).body;
        assertFalse(totpLogin.path("setupRequired").asBoolean());
        assertFalse(totpLogin.path("emailAvailable").asBoolean());
        user.context();
        user.call(
                403, "POST", "/auth/mfa/email/send",
                Map.of("challenge", totpLogin.path("challenge").asText()));
    }

    @Test
    void retentionOnlyPurgesEligibleEvents() {
        var id = Api.newId();
        db.update(
                "insert into audit_event(id,request_id,action,result,created_at)"
                        + " values(?,?,'TEST','SUCCESS',now()-interval '31 days')",
                id,
                id);
        assertThrows(
                org.springframework.dao.DataAccessException.class,
                () -> db.update("delete from audit_event where id=?", id));
        assertThrows(IllegalArgumentException.class, () -> expiration.purge(1));
        assertEquals(0, expiration.purge(60));
        assertEquals(1, expiration.purge(30));
        assertNull(db.one("select id from audit_event where id=?", id));
    }

    @Test
    void oauthInvitationRequiresVerifiedEmailAndKeepsMfaAndProviderBoundaries() throws Exception {
        doReturn(true).when(gitlab).configured();
        doReturn(true).when(github).configured();
        doReturn("invite-access").when(github).exchange(eq("invite-code"), anyString(), eq(false));
        doReturn("invite-repositories").when(github).exchange(eq("test-code"), anyString(), eq(true));
        doReturn(mapper.readTree("[]")).when(github).get("invite-repositories", "user/repos?per_page=1");
        doReturn(mapper.readTree("""
                [{"id":991,"full_name":"org/privado","private":true,"default_branch":"main",
                  "owner":{"id":12,"type":"Organization"},"permissions":{"push":true}}]
                """)).when(github).get(eq("invite-repositories"), startsWith("user/repos?per_page=50"));
        doReturn("unverified-access")
                .when(github).exchange(eq("unverified-code"), anyString(), eq(false));
        doReturn(mapper.readTree(
                """
                {"id":9861,"login":"invite-hub","name":"  Nome do GitHub  ","email":"public@example.test"}
                """))
                .when(github).get(anyString(), eq("user"));
        doReturn(mapper.readTree(
                """
                [{"email":"public@example.test","verified":true},
                 {"email":"INVITE-HUB@example.test","verified":true}]
                """))
                .when(github).get("invite-access", "user/emails?per_page=100&page=1");
        doReturn(mapper.readTree(
                """
                [{"email":"invite-hub@example.test","verified":false}]
                """))
                .when(github).get("unverified-access", "user/emails?per_page=100&page=1");
        doReturn(mapper.readTree(
                "{\"sub\":\"9862\",\"preferred_username\":\"invite-lab\","
                        + "\"email\":\"invite-lab@example.test\",\"email_verified\":false}"))
                .when(gitlab).identity(eq("unverified-code"), anyString());
        doReturn(mapper.readTree(
                "{\"sub\":\"9862\",\"preferred_username\":\"invite-lab\","
                        + "\"email\":\"invite-lab@example.test\",\"email_verified\":true}"))
                .when(gitlab).identity(eq("invite-code"), anyString());

        for (String provider : List.of("gitlab", "github")) {
            String address = "invite-" + (provider.equals("gitlab") ? "lab" : "hub") + "@example.test";
            String team = Api.newId();
            String invite = Crypto.token();
            db.update("insert into team(id,name) values(?,?)", team, "Convite " + provider);
            db.update(
                    "insert into invitation(id,hash,email,team_id,role,expires_at)"
                            + " values(?,?,?,?,'DEVELOPER',now()+interval '1 hour')",
                    Api.newId(), Crypto.digest(invite), address, team);
            var browser = new Browser();
            browser.context();
            String start = "/" + provider + "/start";
            String complete = "/" + provider + "/complete";
            Map<String, String> input = Map.of("purpose", "invitation", "invitationToken", invite);
            String state = oauthState(browser.call(200, "POST", start, input));
            var unverified = Map.of("state", state, "code", "unverified-code");
            if (provider.equals("gitlab")) browser.call(403, "POST", "/github/complete", unverified);
            assertProblem(browser.call(403, "POST", complete, unverified), "INVITATION_EMAIL_MISMATCH");
            assertNull(db.one("select id from app_user where email=?", address));
            var callback = Map.of(
                    "state", oauthState(browser.call(200, "POST", start, input)), "code", "invite-code");
            var result = browser.call(200, "POST", complete, callback).body;
            assertEquals("mfa", result.path("step").asText());
            assertEquals(provider.equals("github"), result.path("githubInvitation").asBoolean());
            assertTrue(result.path("setupRequired").asBoolean());
            browser.call(401, "GET", "/auth/me", null);
            assertNotNull(db.one(
                    "select u.id from app_user u join membership m on m.user_id=u.id"
                            + " where u.email=? and u.password_hash is null and u.email_verified"
                            + " and m.team_id=?", address, team));
            browser.context();
            browser.call(403, "POST", complete, callback);
            browser.call(401, "POST", start, input);

            if (provider.equals("github"))
                browser.call(401, "POST", "/github/start", Map.of("purpose", "repositories"));
            String challenge = result.path("challenge").asText();
            browser.call(
                    200,
                    "POST",
                    "/auth/mfa/confirm",
                    Map.of("challenge", challenge, "code", setupCode(browser, challenge)));
            var user = browser.call(200, "GET", "/auth/me", null).body.path("user");
            assertEquals(address, user.path("email").asText());
            if (provider.equals("github")) {
                assertEquals("Nome do GitHub", user.path("displayName").asText());
                browser.call(409, "GET", "/github/catalog", null);
                browser.context();
                var connected = browser.call(
                        200, "POST", "/github/complete", start(browser, "repositories", "")).body;
                assertEquals("repositoriesConnected", connected.path("step").asText());
                var repo = browser.call(200, "GET", "/github/catalog", null).body.path("items").get(0);
                assertEquals("org/privado", repo.path("name").asText());
                assertEquals("Organizações", repo.path("category").asText());
            } else assertFalse(user.has("displayName"));
        }
    }

    private String oauthState(Result redirect) {
        return redirect.body.path("url").asText().split("&state=")[1].split("&")[0];
    }

    private Map<String, String> start(Browser browser, String purpose, String password) {
        var url =
                browser.call(
                                200,
                                "POST",
                                "/github/start",
                                Map.of("purpose", purpose, "password", password))
                        .body
                        .path("url")
                        .asText();
        assertTrue(url.contains("code_challenge_method=S256"));
        assertTrue(url.contains(purpose.equals("repositories") ? "scope=repo" : "scope=read%3Auser"));
        return Map.of("code", "test-code", "state", url.split("&state=")[1].split("&")[0]);
    }

    private void githubFlow(Browser admin, String team, String another, String uid, String password,
            JsonNode recoveryCodes)
            throws Exception {
        String token = "test-delegated";
        doReturn(true).when(github).configured();
        doReturn(token).when(github).exchange(eq("test-code"), anyString(), anyBoolean());
        doAnswer(
                        inv -> {
                            String path = inv.getArgument(1);
                            if (path.equals("user"))
                                return mapper.readTree(
                                        """
                                        {"id":987,"login":"user-test","email":"other@example.test"}
                                        """);
                            if (path.startsWith("user/repos"))
                                return mapper.readTree(
                                        """
[{"id":991,"full_name":"org/test","owner":{"id":7,"type":"Organization"},"permissions":{"push":true}},
 {"id":992,"full_name":"my/test","owner":{"id":987,"type":"User"}},
 {"id":993,"full_name":"other/test","owner":{"id":800,"type":"User"}}]
""");
                            if (path.equals("repositories/991"))
                                return mapper.readTree(
                                        """
{"id":991,"full_name":"org/test","permissions":{"push":true},"owner":{"id":7}}
""");
                            if (path.equals("repositories/993"))
                                return mapper.readTree("""
                                        {"id":993,"full_name":"other/test","permissions":{"push":false}}
                                        """);
                            if (path.endsWith("workflows/deploy.yml"))
                                return mapper.readTree(
                                        """
{"path":".github/workflows/deploy.yml","state":"active","id":599}
""");
                            if (path.endsWith("branches/main") || path.endsWith("branches/develop"))
                                return mapper.valueToTree(
                                        Map.of("commit", Map.of("sha", "b".repeat(40))));
                            throw new AssertionError(path);
                        })
                .when(github)
                .get(eq(token), anyString());
        var invited = new Browser();
        var invitedId = invite(admin, invited, team, "other@example.test", "DEVELOPER");
        var other = new Browser();
        other.context();
        other.call(401, "POST", "/github/complete", start(other, "login", ""));
        invited.call(
                200,
                "POST",
                "/github/complete",
                start(invited, "link", "senha-de-usuario-teste"));
        var duplicate = admin.call(409, "POST", "/github/complete", start(admin, "link", password));
        assertEquals("GITHUB_CONFLICT", duplicate.body.path("code").asText());
        assertEquals(
                invitedId,
                db.one("select user_id from github_account where github_id=?", 987).get("userId"));
        invited.call(
                200,
                "DELETE",
                "/github/account",
                Map.of("password", "senha-de-usuario-teste"));
        var link = start(admin, "link", password);
        other.call(403, "POST", "/github/complete", link);
        admin.context();
        admin.call(200, "POST", "/github/complete", link);
        admin.call(403, "POST", "/github/complete", link);
        admin.call(409, "GET", "/github/catalog", null);
        admin.call(200, "POST", "/github/complete", start(admin, "repositories", ""));
        assertNotEquals(
                token,
                db.one("select credential from github_account where user_id=?", uid)
                        .get("credential"));
        var items = admin.call(200, "GET", "/github/catalog?page=2", null).body.path("items");
        assertEquals("Organizações", items.get(0).path("category").asText());
        assertEquals("Pessoais", items.get(1).path("category").asText());
        assertEquals("Colaborações", items.get(2).path("category").asText());
        assertFalse(items.get(2).path("writable").asBoolean());
        assertProblem(admin.call(403, "POST", "/github/requests",
                Map.of("teamId", team, "repositoryId", 993, "branch", "main",
                        "workflowFile", "deploy.yml")), "GITHUB_WRITE");

        String isolatedToken = "test-delegated-other";
        doReturn(isolatedToken).when(github).exchange(eq("other-code"), anyString(), anyBoolean());
        doReturn(mapper.readTree("""
                {"id":988,"login":"isolated-user"}
                """)).when(github).get(isolatedToken, "user");
        doReturn(mapper.readTree("""
                [{"id":994,"full_name":"isolated/private","private":true,
                  "owner":{"id":988,"type":"User"},"permissions":{"push":true}}]
                """)).when(github).get(eq(isolatedToken), startsWith("user/repos?"));
        for (String purpose : List.of("link", "repositories")) {
            var request = new HashMap<>(start(invited, purpose, "senha-de-usuario-teste"));
            request.put("code", "other-code");
            invited.call(200, "POST", "/github/complete", request);
        }
        var isolated = invited.call(200, "GET", "/github/catalog", null).body.path("items");
        assertEquals(1, isolated.size());
        assertEquals("isolated/private", isolated.get(0).path("name").asText());
        assertEquals(items, admin.call(200, "GET", "/github/catalog?page=2", null).body.path("items"));
        var input =
                Map.of(
                        "teamId",
                        team,
                        "repositoryId",
                        991,
                        "branch",
                        "main",
                        "workflowFile",
                        "deploy.yml");
        var key = admin.call(200, "POST", "/github/requests", input).body.path("id").asText();
        var approval = "/github/requests/" + key + "/approve";
        admin.call(200, "POST", approval, Map.of());
        admin.call(404, "POST", approval, Map.of());
        assertTrue(
                admin.call(200, "GET", "/github/repositories?teamId=" + team, null)
                        .body
                        .toString()
                        .contains("org/test"));
        var second = new HashMap<String, Object>(input);
        second.put("branch", "develop");
        second.put("teamId", another);
        String secondId =
                admin.call(200, "POST", "/github/requests", second).body.path("id").asText();
        admin.call(200, "POST", "/github/requests/" + secondId + "/approve", Map.of());
        assertFalse(
                admin.call(200, "GET", "/github/repositories?teamId=" + team, null)
                        .body
                        .toString()
                        .contains("develop"));
        var project = new HashMap<String, Object>(input);
        project.put("name", "Teraploy");
        project.put("internalPort", 8080);
        project.put("healthPath", "/health");
        project.put("branch", "develop");
        admin.callWith(409, "POST", "/projects", project, Map.of("Idempotency-Key", Api.newId()));
        project.put("branch", "main");
        var pid =
                admin.callWith(
                                201,
                                "POST",
                                "/projects",
                                project,
                                Map.of("Idempotency-Key", Api.newId()))
                        .body
                        .path("id")
                        .asText();
        var ssh = mock(SshPublisher.class);
        var runtime = new GitHubRuntime(github, db, ssh);
        String sha = "b".repeat(40);
        String runs = "repos/org/test/actions/runs/";
        String dispatch = "repos/org/test/actions/workflows/599/dispatches";
        doReturn(
                        mapper.valueToTree(Map.of("workflow_run_id", 1200)),
                        mapper.createObjectNode(),
                        mapper.createObjectNode())
                .when(github)
                .api(eq(token), eq(dispatch), any());
        for (int i = 0; i < 3; i++) {
            String op =
                    admin.callWith(
                                    202,
                                    "POST",
                                    "/projects/" + pid + "/deployments",
                                    Map.of(),
                                    Map.of("Idempotency-Key", Api.newId()))
                            .body
                            .path("id")
                            .asText();
            assertTrue(worker.tick(runtime));
            var run = mapper.createObjectNode();
            run.put("id", 1200)
                    .put("event", "workflow_dispatch")
                    .put("workflow_id", 599)
                    .put("head_branch", "main")
                    .put("display_title", "Teraploy " + op)
                    .put("head_sha", i == 0 ? "a".repeat(40) : sha)
                    .put("run_attempt", 1)
                    .put("status", "completed")
                    .put("conclusion", "success")
                    .putObject("repository")
                    .put("id", 991);
            doReturn(run).when(github).get(token, runs + "1200");
            if (i > 0) {
                var candidates =
                        i == 1 ? List.of(run, run.deepCopy().put("id", 1201)) : List.of(run);
                doReturn(
                                mapper.valueToTree(
                                        Map.of(
                                                "workflow_runs",
                                                candidates,
                                                "total_count",
                                                candidates.size())))
                        .when(github)
                        .get(eq(token), startsWith("repos/org/test/actions/workflows/599/runs?"));
            }
            if (i == 2) {
                var jobs = mapper.readTree("""
                        {"total_count":1,"jobs":[{"name":"Publicar imagem","status":"completed",
                        "conclusion":"success","steps":[{"name":"Build","status":"completed",
                        "conclusion":"success","output":"não publicar"}]}]}
                        """);
                doReturn(jobs).when(github).get(token, runs + "1200/attempts/1/jobs?per_page=12");
                String artifact = "teraploy-" + op + "-1-" + DIGEST.substring(7);
                doReturn(
                                mapper.valueToTree(
                                        Map.of(
                                                "total_count",
                                                1,
                                                "artifacts",
                                                List.of(
                                                        Map.of(
                                                                "name", artifact, "expired",
                                                                false)))))
                        .when(github)
                        .get(token, runs + "1200/artifacts?per_page=100");
                when(ssh.publish(any(), eq(sha), eq(DIGEST), eq("run-1200-1"), anyMap()))
                        .thenReturn(new RuntimeAdapter.Published(DIGEST, sha, "run-1200-1"));
                resume(runtime, op);
            }
            resume(runtime, op);
            var row =
                    db.one(
                            "select status::text,error_code,sha,digest,run_id from operation where"
                                    + " id=?",
                            op);
            if (i < 2) {
                assertEquals(i == 0 ? "RUN_MISMATCH" : "AMBIGUOUS_RUN", row.get("errorCode"));
                verifyNoInteractions(ssh);
            } else {
                assertEquals("SUCCEEDED", row.get("status"));
                assertEquals(1200L, row.get("runId"));
                var audit =
                        admin.call(200, "GET", "/audit?teamId=" + team + "&limit=100", null).body;
                assertTrue(audit.toString().contains("\"deployId\":\"" + op + "\""));
                assertFalse(audit.toString().contains(token));
                assertEquals(DIGEST, row.get("digest"));
                assertEquals(sha, row.get("sha"));
                var build = admin.call(200, "GET", "/projects/" + pid + "/operations/" + op, null)
                        .body.path("buildProgress");
                var step = build.path("jobs").path(0).path("steps").path(0);
                assertEquals("Build", step.path("name").asText());
                assertEquals("success", step.path("conclusion").asText());
                assertFalse(step.has("output"));
            }
        }
        verify(github, times(3)).api(eq(token), eq(dispatch), any());
        var queuedBeforeRevocation = admin.callWith(202, "POST",
                "/projects/" + pid + "/deployments", Map.of(), headers(null)).body;
        String revokedOperation = queuedBeforeRevocation.path("id").asText();
        doThrow(GitHubClient.reconnect()).when(github).get(token, "repositories/991");
        assertTrue(worker.tick(runtime));
        var rejected = admin.call(200, "GET",
                queuedBeforeRevocation.path("statusUrl").asText().substring(Api.PREFIX.length()), null).body;
        assertEquals("GITHUB_RECONNECT", rejected.path("errorCode").asText());
        verify(github, times(3)).api(eq(token), eq(dispatch), any());
        var revokedAudit = db.all("select request_id,action,result from audit_event where target_id=?",
                revokedOperation);
        assertEquals(2, revokedAudit.size());
        assertEquals(revokedAudit.get(0).get("requestId"), revokedAudit.get(1).get("requestId"));
        assertTrue(revokedAudit.stream().anyMatch(event ->
                "DEPLOY_WORKER".equals(event.get("action")) && "FAILED".equals(event.get("result"))));
        assertFalse(revokedAudit.toString().contains(token));
        var login = other.call(200, "POST", "/github/complete", start(other, "login", "")).body;
        assertEquals("mfa", login.get("step").asText());
        other.call(401, "GET", "/auth/me", null);
        doThrow(GitHubClient.reconnect()).when(github).get(eq(token), startsWith("user/repos?"));
        var revoked = admin.call(409, "GET", "/github/catalog", null).body;
        assertEquals("GITHUB_RECONNECT", revoked.path("code").asText());
        assertPasswordMfaAfterGithubChange(uid, password, recoveryCodes.get(6).asText());
        admin.call(200, "DELETE", "/github/account", Map.of("password", password));
        admin.call(409, "GET", "/github/catalog", null);
        assertFalse(
                admin.call(200, "GET", "/github/account", null).body.path("connected").asBoolean());
        assertTrue(
                admin.call(200, "GET", "/github/repositories?teamId=" + team, null)
                        .body
                        .toString()
                        .contains("org/test"));
        var unlinked = new Browser();
        unlinked.context();
        unlinked.call(401, "POST", "/github/complete", start(unlinked, "login", ""));
        assertPasswordMfaAfterGithubChange(uid, password, recoveryCodes.get(7).asText());
    }

    private void assertPasswordMfaAfterGithubChange(String uid, String password, String recoveryCode) {
        var browser = new Browser();
        browser.context();
        var login = browser.call(200, "POST", "/auth/login",
                Map.of("email", "admin@example.test", "password", password)).body;
        assertEquals("mfa", login.path("step").asText());
        browser.call(401, "GET", "/auth/me", null);
        browser.context();
        browser.call(200, "POST", "/auth/mfa/verify",
                Map.of("challenge", login.path("challenge").asText(), "code", recoveryCode));
        assertEquals(uid, browser.call(200, "GET", "/auth/me", null).body.path("user").path("id").asText());
    }

    private void verifyFailedStagingAndLostReceipt(Browser dev, String path, String activeId)
            throws Exception {
        var settings = new org.springframework.mock.env.MockEnvironment()
                .withProperty("VPS_HOST", "localhost")
                .withProperty("VPS_KEY", "unused")
                .withProperty("VPS_SFTP_KEY", "unused")
                .withProperty("VPS_KNOWN_HOSTS", "unused");
        var publisherDb = mock(Db.class);
        var publisher = new SshPublisher(mapper, settings, publisherDb);
        var staging = mock(SftpStaging.class);
        when(staging.upload(anyString(), anyString(), anyMap()))
                .thenThrow(new java.io.IOException("Falha simulada no envio SFTP"));
        org.springframework.test.util.ReflectionTestUtils.setField(publisher, "staging", staging);
        var failed = dev.callWith(202, "POST", path + "/deployments", Map.of(), headers(null)).body;
        var stagedRuntime = mock(RuntimeAdapter.class);
        when(stagedRuntime.execute(any(), any(), any(), any())).thenAnswer(invocation ->
                publisher.publish(invocation.getArgument(0), "b".repeat(40), DIGEST,
                        "run-45-1", Map.of("LABEL", "test-value")));
        assertTrue(worker.tick(stagedRuntime));
        verify(staging).upload(anyString(), eq(failed.path("id").asText()), anyMap());
        verifyNoInteractions(publisherDb);
        var failedStatus = dev.call(200, "GET",
                failed.path("statusUrl").asText().substring(Api.PREFIX.length()), null).body;
        assertEquals("FAILED", failedStatus.path("status").asText());
        assertEquals("SFTP_STAGING_FAILED", failedStatus.path("errorCode").asText());
        assertEquals(activeId, dev.call(200, "GET", path, null).body.path("activeDeployment").path("id").asText());

        var queued = dev.callWith(202, "POST", path + "/deployments", Map.of(), headers(null)).body;
        String id = queued.path("id").asText();
        String url = queued.path("statusUrl").asText().substring(Api.PREFIX.length());
        var receipt = new RuntimeAdapter.Published(DIGEST, "b".repeat(40), "run-46-1");
        var runtime = mock(RuntimeAdapter.class, CALLS_REAL_METHODS);
        doReturn(new RuntimeAdapter.Unknown()).when(runtime).execute(any(), any(), any(), any());
        doReturn(receipt).when(runtime).inspect(argThat(request -> request.operationId().equals(id)));
        assertTrue(worker.tick(runtime));
        assertEquals("RECONCILING", dev.call(200, "GET", url, null).body.path("status").asText());
        resume(runtime, id);
        verify(runtime, times(1)).execute(any(), any(), any(), any());
        verify(runtime, times(1)).inspect(argThat(request -> request.operationId().equals(id)));
        var result = dev.call(200, "GET", url, null).body;
        assertEquals("SUCCEEDED", result.path("status").asText());
        assertEquals(DIGEST, result.path("digest").asText());
        assertEquals(id, dev.call(200, "GET", path, null).body.path("activeDeployment").path("id").asText());

        String projectId = path.substring("/projects/".length());
        db.update("update operation set container_id=? where id=?", "c".repeat(64), id);
        var fallbackCheck = new SshPublisher(mapper, settings, db);
        assertEquals("c".repeat(64), fallbackCheck.eligibleFallback(projectId).get("containerId"));
        dev.callWith(204, "DELETE", path + "/env/LABEL", null, headers("\"2\""));
        assertTrue(fallbackCheck.eligibleFallback(projectId).isEmpty());

        var stopped = dev.callWith(202, "POST", path + "/deployments", Map.of(), headers(null)).body;
        db.update("update operation set phase='PUBLISHING',status='RUNNING' where id=?",
                stopped.path("id").asText());
        assertProblem(dev.callWith(409, "PUT", path + "/env/LABEL", Map.of("value", "novo"),
                headers("\"3\"")), "OPERATION_ACTIVE");
        var stoppedRuntime = mock(RuntimeAdapter.class);
        when(stoppedRuntime.resume(any(), any(), any(), any())).thenReturn(new RuntimeAdapter.Stopped());
        assertTrue(worker.tick(stoppedRuntime));
        var status = dev.call(200, "GET",
                stopped.path("statusUrl").asText().substring(Api.PREFIX.length()), null).body;
        assertEquals("FAILED", status.path("status").asText());
        assertEquals("VPS_STOPPED", status.path("errorCode").asText());
        assertFalse(dev.call(200, "GET", path, null).body.path("activeDeployment").isObject());
    }

    private void resume(RuntimeAdapter runtime, String id) {
        assertEquals(
                1,
                db.update(
                        "update job set available_at=date_trunc('milliseconds', now()) where operation_id=?",
                        id));
        assertTrue(worker.tick(runtime));
    }

    private String setupCode(Browser browser, String challenge) {
        var setup =
                browser.call(200, "POST", "/auth/mfa/setup", Map.of("challenge", challenge)).body;
        String seed =
                Arrays.stream(URI.create(setup.get("otpauthUri").asText()).getQuery().split("&"))
                        .filter(pair -> pair.startsWith("secret="))
                        .findFirst()
                        .orElseThrow()
                        .substring(7);
        return Crypto.totp(seed, Instant.now().getEpochSecond() / 30);
    }

    private static Map<String, String> headers(String etag) {
        if (etag == null) return Map.of("Idempotency-Key", Api.newId());
        return Map.of("Idempotency-Key", Api.newId(), "If-Match", etag);
    }

    private void validateInvitationResendAndSmtpFailure(Browser admin, String team) {
        org.springframework.test.util.ReflectionTestUtils.setField(
                invitationDelivery, "sender", "invite@example.test");
        var messages = new ArrayList<SimpleMailMessage>();
        doAnswer(invocation -> {
            messages.add(invocation.getArgument(0));
            return null;
        }).when(mail).send(any(SimpleMailMessage.class));
        try {
            var input = Map.of("email", "resend-test@example.test", "teamId", team, "role", "VIEWER");
            var first = admin.call(201, "POST", "/admin/invitations", input).body;
            var second = admin.call(201, "POST", "/admin/invitations", input).body;
            assertNotEquals(first.path("id").asText(), second.path("id").asText());
            assertFalse(first.has("link"));
            assertFalse(second.has("link"));
            assertEquals(2, messages.size());
            var guest = new Browser();
            guest.context();
            for (int index = 0; index < messages.size(); index++) {
                String token = messages.get(index).getText().split("#token=")[1].split("\\s")[0];
                var acceptance = Map.of("token", token, "password", "senha-de-usuario-teste");
                guest.call(index == 0 ? 401 : 201, "POST", "/auth/invitations/accept", acceptance);
                if (index == 1) guest.call(401, "POST", "/auth/invitations/accept", acceptance);
            }
            doThrow(new org.springframework.mail.MailSendException("SMTP de teste indisponível"))
                    .when(mail).send(any(SimpleMailMessage.class));
            var failure = admin.call(201, "POST", "/admin/invitations",
                    Map.of("email", "smtp-test@example.test", "teamId", team, "role", "VIEWER")).body;
            assertFalse(failure.path("token").asText().isBlank());
            assertTrue(failure.path("link").asText().endsWith("#token=" + failure.path("token").asText()));
        } finally {
            reset(mail);
            org.springframework.test.util.ReflectionTestUtils.setField(invitationDelivery, "sender", "");
        }
    }

    private String invite(Browser admin, Browser user, String team, String address, String role) {
        String token =
                admin.call(
                                201,
                                "POST",
                                "/admin/invitations",
                                Map.of("email", address, "teamId", team, "role", role))
                        .body
                        .get("token")
                        .asText();
        var password = "senha-de-usuario-teste";
        user.context();
        user.call(
                401,
                "POST",
                "/auth/invitations/accept",
                Map.of("token", token, "password", password, "email", "wrong@example.test"));
        var body = Map.of("token", token, "password", password, "email", address);
        String uid =
                user.call(201, "POST", "/auth/invitations/accept", body).body.get("id").asText();
        user.call(401, "POST", "/auth/invitations/accept", body);
        var login = user.call(
                        200, "POST", "/auth/login", Map.of("email", address, "password", password))
                .body;
        assertEquals("mfa", login.path("step").asText());
        assertFalse(login.path("emailAvailable").asBoolean());
        user.call(401, "GET", "/auth/me", null);
        user.context();
        String challenge = login.path("challenge").asText();
        user.call(403, "POST", "/auth/mfa/email/send", Map.of("challenge", challenge));
        var verified = user.call(
                200, "POST", "/auth/mfa/confirm",
                Map.of("challenge", challenge, "code", setupCode(user, challenge)));
        user.recoveryCode = verified.body.path("recoveryCodes").path(0).asText();
        user.context();
        return uid;
    }

    private static void assertProblem(Result result, String code) {
        assertEquals(code, result.body.path("code").asText());
        assertFalse(result.body.path("message").asText().isBlank());
        var requestId = result.body.path("requestId").asText();
        assertDoesNotThrow(() -> UUID.fromString(requestId));
        assertEquals(requestId, result.response.headers().firstValue("X-Request-Id").orElseThrow());
    }

    record Result(HttpResponse<String> response, JsonNode body) {}

    class Browser {
        final Map<String, String> cookies = new LinkedHashMap<>();
        String csrf;
        String recoveryCode;

        void context() {
            csrf = call(200, "GET", "/auth/context", null).body.get("csrfToken").asText();
        }

        Result call(int expected, String method, String path, Object body) {
            return callWith(expected, method, path, body, Map.of());
        }

        Result callWith(
                int expected,
                String method,
                String path,
                Object body,
                Map<String, String> headers) {
            try {
                var builder =
                        HttpRequest.newBuilder(
                                        URI.create("http://127.0.0.1:" + port + Api.PREFIX + path))
                                .header("Origin", ORIGIN);
                if (csrf != null) builder.header("X-CSRF-Token", csrf);
                synchronized (cookies) {
                    if (!cookies.isEmpty())
                        builder.header(
                                "Cookie",
                                String.join(
                                        "; ",
                                        cookies.entrySet().stream()
                                                .map(
                                                        entry ->
                                                                entry.getKey()
                                                                        + "="
                                                                        + entry.getValue())
                                                .toList()));
                }
                headers.forEach(builder::setHeader);
                if (body != null) builder.header("Content-Type", "application/json");
                var response =
                        http.send(
                                builder.method(
                                                method,
                                                body == null
                                                        ? HttpRequest.BodyPublishers.noBody()
                                                        : HttpRequest.BodyPublishers.ofString(
                                                                mapper.writeValueAsString(body)))
                                        .build(),
                                HttpResponse.BodyHandlers.ofString());
                assertEquals(
                        expected,
                        response.statusCode(),
                        () -> method + " " + path + " " + response.body());
                synchronized (cookies) {
                    response.headers()
                            .allValues("Set-Cookie")
                            .forEach(
                                    value -> {
                                        String[] cookie = value.split(";", 2)[0].split("=", 2);
                                        if (cookie[1].isEmpty()) cookies.remove(cookie[0]);
                                        else cookies.put(cookie[0], cookie[1]);
                                    });
                }
                return new Result(
                        response,
                        response.body().isEmpty() ? null : mapper.readTree(response.body()));
            } catch (Exception error) {
                throw new IllegalStateException(error);
            }
        }
    }
}

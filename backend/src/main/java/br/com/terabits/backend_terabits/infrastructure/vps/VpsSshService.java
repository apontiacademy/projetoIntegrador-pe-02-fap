package br.com.terabits.backend_terabits.infrastructure.vps;

import br.com.terabits.backend_terabits.security.InputSanitizer;
import com.jcraft.jsch.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;

@Service
public class VpsSshService {

    private static final Logger log = LoggerFactory.getLogger(VpsSshService.class);
    private static final int CONNECT_TIMEOUT_MS = 10_000;

    private final String host;
    private final int port;
    private final String username;
    private final String privateKeyPath;
    private final String appsBaseDir;
    private final InputSanitizer sanitizer;

    public VpsSshService(
        @Value("${terabits.vps.host}") String host,
        @Value("${terabits.vps.port}") int port,
        @Value("${terabits.vps.username}") String username,
        @Value("${terabits.vps.private-key-path}") String privateKeyPath,
        @Value("${terabits.vps.apps-base-dir}") String appsBaseDir,
        InputSanitizer sanitizer
    ) {
        this.host = host;
        this.port = port;
        this.username = username;
        this.privateKeyPath = privateKeyPath;
        this.appsBaseDir = appsBaseDir;
        this.sanitizer = sanitizer;
    }

    public void deployContainer(
        String rawSlug,
        String rawImageTag,
        int externalPort,
        int internalPort,
        Map<String, String> envVars
    ) {
        String slug = sanitizer.sanitizeSlug(rawSlug);
        String imageTag = sanitizer.sanitizeImageTag(rawImageTag);
        String appDir = appsBaseDir + "/" + slug;
        String envFilePath = appDir + "/.env";

        Session session = null;
        try {
            session = openSession();

            executeCommand(session, "mkdir -p " + appDir);
            uploadEnvFile(session, envFilePath, envVars);

            // Guarda a versão atual parada: se a nova não responder, ela volta.
            String previous = slug + ".old";
            executeCommand(session, "docker pull " + imageTag);
            executeCommand(session, String.format(
                "docker rm -f %2$s >/dev/null 2>&1; if docker inspect %1$s >/dev/null 2>&1; then "
                    + "docker rename %1$s %2$s && docker stop %2$s; fi", slug, previous));
            try {
                executeCommand(session, String.format(
                    "docker run -d --name %s --restart unless-stopped -p %d:%d --env-file %s %s",
                    slug, externalPort, internalPort, envFilePath, imageTag));
                checkHealth(session, slug, internalPort);
            } catch (Exception e) {
                executeCommand(session, String.format(
                    "docker rm -f %1$s >/dev/null 2>&1; if docker inspect %2$s >/dev/null 2>&1; then "
                        + "docker rename %2$s %1$s && docker start %1$s; fi", slug, previous));
                throw e;
            }
            executeCommand(session, "docker rm -f " + previous + " >/dev/null 2>&1 || true");
            log.info("Deploy concluído na VPS para app '{}' (imagem: {}, porta {}->{})", slug, imageTag, externalPort, internalPort);
        } catch (Exception e) {
            throw new IllegalStateException("Falha na execução SSH/SFTP na VPS para '" + slug + "': " + e.getMessage(), e);
        } finally {
            if (session != null && session.isConnected()) {
                session.disconnect();
            }
        }
    }

    // Qualquer resposta abaixo de 500 vale. Se não houver /health (404), testa a raiz.
    private void checkHealth(Session session, String slug, int internalPort) throws Exception {
        String curl = "docker run --rm --network container:" + slug
            + " curlimages/curl:latest -s -o /dev/null -m 3 -w '%{http_code}' http://127.0.0.1:" + internalPort;
        String last = "sem resposta";
        for (int attempt = 0; attempt < 10; attempt++) {
            Thread.sleep(2000);
            try {
                String code = executeCommand(session, curl + "/health").trim();
                if (code.equals("404")) {
                    code = executeCommand(session, curl + "/").trim();
                }
                if (Integer.parseInt(code) < 500) {
                    return;
                }
                last = "HTTP " + code;
            } catch (IllegalStateException e) {
                last = "sem resposta na porta " + internalPort;
            }
        }
        throw new IllegalStateException("A aplicação não passou na verificação de saúde (" + last + ").");
    }

    public void removeApplication(String rawSlug) {
        String slug = sanitizer.sanitizeSlug(rawSlug);
        Session session = null;
        try {
            session = openSession();
            executeCommand(session, "docker rm -f " + slug + " " + slug + ".old >/dev/null 2>&1; rm -rf "
                + appsBaseDir + "/" + slug);
        } catch (Exception e) {
            throw new IllegalStateException("Não foi possível remover '" + slug + "' da VPS: " + e.getMessage(), e);
        } finally {
            if (session != null && session.isConnected()) {
                session.disconnect();
            }
        }
    }

    public String getContainerLogs(String rawSlug, int tailLines) {
        String slug = sanitizer.sanitizeSlug(rawSlug);
        int safeLines = Math.max(10, Math.min(tailLines, 1000));

        Session session = null;
        try {
            session = openSession();
            return executeCommand(session, String.format(
                "if docker inspect %1$s >/dev/null 2>&1; then docker logs --tail %2$d %1$s 2>&1; "
                    + "else echo 'Nenhum contêiner em execução. Faça um deploy concluído para ver os logs.'; fi",
                slug, safeLines));
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao obter logs do container '" + slug + "': " + e.getMessage(), e);
        } finally {
            if (session != null && session.isConnected()) {
                session.disconnect();
            }
        }
    }

    private Session openSession() throws JSchException {
        Path keyPath = resolvePrivateKeyPath();
        JSch jsch = new JSch();
        jsch.addIdentity(keyPath.toAbsolutePath().toString());

        Session session = jsch.getSession(username, host, port);
        Properties config = new Properties();
        config.put("StrictHostKeyChecking", "no");
        session.setConfig(config);
        session.connect(CONNECT_TIMEOUT_MS);
        return session;
    }

    private Path resolvePrivateKeyPath() {
        Path configured = Path.of(privateKeyPath);
        if (Files.exists(configured)) {
            return configured;
        }
        Path parentRelative = Path.of("..").resolve(configured).normalize();
        if (Files.exists(parentRelative)) {
            return parentRelative;
        }
        throw new IllegalStateException("Chave privada SSH não encontrada em: " + configured.toAbsolutePath());
    }

    private void uploadEnvFile(Session session, String remotePath, Map<String, String> envVars) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : envVars.entrySet()) {
            String key = sanitizer.sanitizeEnvKey(entry.getKey());
            String value = entry.getValue() == null ? "" : entry.getValue().replace("\n", "\\n").replace("\r", "");
            sb.append(key).append("=").append(value).append("\n");
        }

        ChannelSftp sftp = (ChannelSftp) session.openChannel("sftp");
        try {
            sftp.connect(CONNECT_TIMEOUT_MS);
            byte[] content = sb.toString().getBytes(StandardCharsets.UTF_8);
            sftp.put(new ByteArrayInputStream(content), remotePath);
            sftp.chmod(0600, remotePath);
        } finally {
            if (sftp.isConnected()) {
                sftp.disconnect();
            }
        }
    }

    private String executeCommand(Session session, String command) throws Exception {
        ChannelExec exec = (ChannelExec) session.openChannel("exec");
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();

        try {
            exec.setCommand(command);
            exec.setOutputStream(stdout);
            exec.setErrStream(stderr);
            exec.connect(CONNECT_TIMEOUT_MS);

            while (!exec.isClosed()) {
                Thread.sleep(100);
            }

            int exitStatus = exec.getExitStatus();
            String outStr = stdout.toString(StandardCharsets.UTF_8);
            String errStr = stderr.toString(StandardCharsets.UTF_8);

            if (exitStatus != 0) {
                throw new IllegalStateException("Comando falhou (exit " + exitStatus + "): " + errStr + " " + outStr);
            }
            return outStr;
        } finally {
            if (exec.isConnected()) {
                exec.disconnect();
            }
        }
    }
}
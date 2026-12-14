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

            String deployCmd = String.join(" && ",
                "docker pull " + imageTag,
                "docker rm -f " + slug + " || true",
                String.format(
                    "docker run -d --name %s --restart unless-stopped -p %d:%d --env-file %s %s",
                    slug, externalPort, internalPort, envFilePath, imageTag
                )
            );

            executeCommand(session, deployCmd);
            log.info("Deploy concluído na VPS para app '{}' (imagem: {}, porta {}->{})", slug, imageTag, externalPort, internalPort);
        } catch (Exception e) {
            throw new IllegalStateException("Falha na execução SSH/SFTP na VPS para '" + slug + "': " + e.getMessage(), e);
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
            return executeCommand(session, "docker logs --tail " + safeLines + " " + slug + " 2>&1");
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
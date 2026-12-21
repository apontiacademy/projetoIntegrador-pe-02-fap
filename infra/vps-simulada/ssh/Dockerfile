FROM alpine:3.20

# Instala OpenSSH server, SFTP server e apenas o CLI do Docker (não o daemon)
RUN apk add --no-cache openssh-server openssh-sftp-server docker-cli python3
COPY --chmod=755 executor.py /usr/local/bin/teraploy-executor
COPY --chmod=755 executor-command.sh /usr/local/bin/teraploy-executor-command

# Cria o usuário dedicado sem senha (apenas login por chave SSH)
# O '*' em /etc/shadow mantém login por senha bloqueado, mas libera autenticação por chave pública no OpenSSH
RUN adduser -D -s /bin/sh teraploy \
    && sed -i 's/^teraploy:!/teraploy:*/' /etc/shadow \
    && mkdir -p /home/teraploy/.ssh /home/teraploy/envs /etc/ssh/host_keys /etc/teraploy/docker-certs \
    && chown -R teraploy:teraploy /home/teraploy/.ssh /home/teraploy/envs \
    && chmod 700 /home/teraploy/.ssh /home/teraploy/envs \
    && mkdir -p /srv/teraploy-sftp/incoming /etc/ssh/staging_keys \
    && chown teraploy:teraploy /srv/teraploy-sftp/incoming \
    && chmod 700 /srv/teraploy-sftp/incoming

# Copia a configuração segura do SSH e o script de inicialização
COPY sshd_config /etc/ssh/sshd_config
COPY entrypoint.sh /usr/local/bin/entrypoint.sh
RUN chmod +x /usr/local/bin/entrypoint.sh

# Wrapper no /usr/local/bin/docker (tem prioridade no PATH sobre /usr/bin/docker)
# Garante que comandos executados via SSH sempre apontem para o Docker interno (vps-dind)
RUN printf '#!/bin/sh\nexport DOCKER_HOST="tcp://vps-dind:2376"\nexport DOCKER_TLS_VERIFY="1"\nexport DOCKER_CERT_PATH="/etc/teraploy/docker-certs"\nexec /usr/bin/docker "$@"\n' > /usr/local/bin/docker \
    && chmod +x /usr/local/bin/docker

EXPOSE 2222 2223
ENTRYPOINT ["/usr/local/bin/entrypoint.sh"]

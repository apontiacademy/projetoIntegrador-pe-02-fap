#!/bin/sh
set -e

# 1) Gera a chave de host do servidor SSH apenas na primeira execução
if [ ! -f /etc/ssh/host_keys/ssh_host_ed25519_key ]; then
  ssh-keygen -t ed25519 -f /etc/ssh/host_keys/ssh_host_ed25519_key -N ""
  chmod 600 /etc/ssh/host_keys/ssh_host_ed25519_key
fi

# 2) Instala a chave pública do Worker com as permissões exatas que o OpenSSH exige
if [ ! -f /run/keys/worker.pub ]; then
  echo "ERRO: Arquivo /run/keys/worker.pub não encontrado." >&2
  exit 1
fi
mkdir -p /home/teraploy/.teraploy
chown teraploy:teraploy /home/teraploy/.teraploy
chmod 700 /home/teraploy/.teraploy
cp /run/keys/worker.pub /home/teraploy/.ssh/authorized_keys
if [ -f /run/keys/executor.pub ]; then
  # A automação não recebe o shell usado na administração manual do laboratório.
  ssh-keygen -l -f /run/keys/executor.pub >/dev/null
  key=$(awk 'NR==1 && $1=="ssh-ed25519" { print $2 }' /run/keys/executor.pub)
  if [ -z "$key" ] || grep -Fq "$key" /run/keys/worker.pub; then
    echo "Use uma chave Ed25519 exclusiva para o executor." >&2
    exit 1
  fi
  printf '\nrestrict,command="/usr/local/bin/teraploy-executor-command" ssh-ed25519 %s\n' "$key" >> /home/teraploy/.ssh/authorized_keys
fi
if [ -f /run/keys/sftp.pub ]; then
  ssh-keygen -l -f /run/keys/sftp.pub >/dev/null
  sftp_key=$(awk 'NR==1 && $1=="ssh-ed25519" { print $2 }' /run/keys/sftp.pub)
  if [ -z "$sftp_key" ] || grep -Fq "$sftp_key" /home/teraploy/.ssh/authorized_keys; then
    echo "Use uma chave Ed25519 exclusiva para o SFTP." >&2
    exit 1
  fi
  printf 'restrict ssh-ed25519 %s\n' "$sftp_key" > /etc/ssh/staging_keys/authorized_keys
  chmod 644 /etc/ssh/staging_keys/authorized_keys
fi
chown -R teraploy:teraploy /home/teraploy/.ssh
chmod 700 /home/teraploy/.ssh
chmod 600 /home/teraploy/.ssh/authorized_keys

# 3) Aguarda o vps-dind gerar todos os certificados TLS e sincroniza com permissão para o usuário teraploy
sync_certs() {
  if [ -f /certs/client/ca.pem ] && [ -f /certs/client/cert.pem ] && [ -f /certs/client/key.pem ]; then
    if ! cmp -s /certs/client/ca.pem /etc/teraploy/docker-certs/ca.pem 2>/dev/null \
       || ! cmp -s /certs/client/cert.pem /etc/teraploy/docker-certs/cert.pem 2>/dev/null \
       || ! cmp -s /certs/client/key.pem /etc/teraploy/docker-certs/key.pem 2>/dev/null; then
      cp /certs/client/ca.pem /etc/teraploy/docker-certs/ca.pem.tmp
      cp /certs/client/cert.pem /etc/teraploy/docker-certs/cert.pem.tmp
      cp /certs/client/key.pem /etc/teraploy/docker-certs/key.pem.tmp
      chown teraploy:teraploy /etc/teraploy/docker-certs/*.tmp
      chmod 600 /etc/teraploy/docker-certs/key.pem.tmp
      chmod 644 /etc/teraploy/docker-certs/ca.pem.tmp /etc/teraploy/docker-certs/cert.pem.tmp
      mv -f /etc/teraploy/docker-certs/ca.pem.tmp /etc/teraploy/docker-certs/ca.pem
      mv -f /etc/teraploy/docker-certs/cert.pem.tmp /etc/teraploy/docker-certs/cert.pem
      mv -f /etc/teraploy/docker-certs/key.pem.tmp /etc/teraploy/docker-certs/key.pem
    fi
  fi
}

echo "Aguardando certificados TLS do vps-dind..."
i=0
while [ ! -f /certs/client/ca.pem ] || [ ! -f /certs/client/cert.pem ] || [ ! -f /certs/client/key.pem ]; do
  i=$((i + 1))
  if [ "$i" -gt 30 ]; then
    echo "ERRO: Timeout aguardando certificados TLS em /certs/client" >&2
    exit 1
  fi
  sleep 1
done

sync_certs

# Mantém os certificados sincronizados caso o vps-dind rotacione ou regenere os arquivos sem reiniciar o vps-ssh
(
  while true; do
    sleep 3
    sync_certs
  done
) &

(
  while true; do
    find /srv/teraploy-sftp/incoming -maxdepth 1 -type f -mmin +15 -delete
    sleep 60
  done
) &

# 4) Inicia o servidor OpenSSH em primeiro plano jogando logs para o console do Docker
exec /usr/sbin/sshd -D -e

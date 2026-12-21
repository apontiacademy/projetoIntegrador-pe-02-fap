# VPS Simulada — Teraploy (MVP / TB-003)

Ambiente local que simula o Data Plane (VPS Linux de destino) da plataforma de deploy, mantendo isolamento total em relação ao Docker do host e ao PostgreSQL do Control Plane.

## Arquitetura e Saltos de Rede

### Fluxo padrão de demonstração (VM descartável Vagrant + VirtualBox)

```text
Host Windows (127.0.0.1)
  ├─ SSH admin Vagrant ──► 127.0.0.1:2200 ──► VM Ubuntu (eth0:22)
  ├─ SSH/SFTP Worker   ──► 127.0.0.1:2222 ──► VM Ubuntu (eth0:2222) ──► [teraploy-vps-ssh:2222] ──► [vps-dind:2376 TLS]
  └─ HTTP Apps         ──► 127.0.0.1:4000-4020 ──► VM Ubuntu (4000-4020) ──► [teraploy-vps-dind:4000-4020] ──► [App]
```

### Fluxo alternativo para desenvolvimento local (Docker Desktop / Docker Engine)

> **Nota (Decisão D07):** Para a demonstração oficial, o `vps-dind` (`privileged: true`) deve rodar dentro da VM descartável Vagrant, sem vínculo com o daemon Docker do host de trabalho. O uso direto no Docker Desktop local sem VM requer registro da decisão D07.

```text
Host de operação (Worker / Navegador)
  ├─ SSH/SFTP ──► 127.0.0.1:2222 ──► [teraploy-vps-ssh:2222]
  │                                       │  (rede interna: vps_internal)
  │                                       └─ Docker CLI via TLS ──► [teraploy-vps-dind:2376]
  │                                                                      │
  └─ HTTP App ──► 127.0.0.1:4000-4020 ───────────────────────────► [teraploy-vps-dind:4000-4020]
                                                                         │
                                                                         └─► [Container da App publicada]
```

## Inventário de Mapeamentos (Demo)

| Host / Origem | Porta | Destino | Protocolo | Finalidade |
| :--- | :--- | :--- | :--- | :--- |
| `127.0.0.1` (loopback) | `2222` | `teraploy-vps-ssh:2222` | TCP (SSH) | Comando restrito do executor e acesso administrativo do laboratório com chaves distintas. |
| `127.0.0.1` (loopback) | `2223` | `teraploy-vps-ssh:2223` | TCP (SFTP) | Chave exclusiva, acesso de `teraploy` confinado a `/incoming` e sem comandos. |
| `127.0.0.1` (loopback) | `4000–4020` | `teraploy-vps-dind:4000–4020` | TCP (HTTP) | Faixa reservada para exposição das aplicações publicadas pelo Worker |
| `127.0.0.1` (loopback) | `4001` | VM `:4001` → `teraploy-vps-dind:4001` → app `:8080` | TCP (HTTP) | Acesso ao [painel na VPS local](../../README.md#painel-na-vps-local) pelo host de apresentação |
| `vps_internal` (rede Docker) | `2376` | `vps-dind:2376` | TCP (Docker TLS) | API TLS do motor Docker interno; acessível apenas de dentro da rede isolada `vps_internal` |
| `127.0.0.1` (opcional Vagrant) | `2200` | `teraploy-vps-lab:22` | TCP (SSH) | SSH administrativo da VM Vagrant (somente quando usado com VirtualBox) |

## Isolamento e Limites de Recursos

- **Zero acesso ao socket do host:** nenhum container monta `/var/run/docker.sock`. O `vps-ssh` controla exclusivamente o `vps-dind` via certificados TLS gerados em volume dedicado (`dind_certs_client`).
- **Redes e volumes separados:** o executor usa rede própria (`vps_internal`) e volumes próprios (`dind_certs_client`, `dind_data`, `ssh_host_keys`), completamente isolados do PostgreSQL e do Control Plane.
- **Limites dos serviços da VPS (Compose):**
  - `teraploy-vps-dind`: `cpus: 1.5`, `mem_limit: 1536m`, `pids_limit: 512`
  - `teraploy-vps-ssh`: `cpus: 0.5`, `mem_limit: 256m`, `pids_limit: 128`
- **Limites padrão recomendados por app publicada pelo Worker:**
  `--memory=256m --cpus=0.5 --pids-limit=128 --security-opt=no-new-privileges:true`

## Pré-requisito: gerar o par de chaves SSH do Worker (fora do repositório)

> **Segurança (RNF08):** como a pasta `infra/vps-simulada/` é compartilhada com a VM Vagrant (`/srv/teraploy-vps`), **NUNCA** gere ou salve a chave privada dentro do repositório. Gere o par de chaves em `$HOME\.ssh\teraploy\` e copie **apenas** a chave pública (`worker.pub`) para `infra/vps-simulada/keys/`.

```powershell
# 1) Gera o par de chaves fora do repositório (no perfil do usuário)
New-Item -ItemType Directory -Force "$HOME\.ssh\teraploy" | Out-Null
ssh-keygen -t ed25519 -f "$HOME\.ssh\teraploy\worker" -N '""' -C "teraploy-worker"

# 2) Copia SOMENTE a chave pública (.pub) para a pasta compartilhada da VPS
Copy-Item "$HOME\.ssh\teraploy\worker.pub" ".\keys\worker.pub"
```

## Como subir (VM descartável Vagrant + VirtualBox — padrão)

```powershell
cd infra\vps-simulada
vagrant up
vagrant ssh -c "cd /srv/teraploy-vps && VPS_BIND_ADDR=0.0.0.0 docker compose up -d --build"
```

> **Alternativa local (Docker Desktop / Docker Engine):**
> ```bash
> cd infra/vps-simulada
> docker compose up -d --build
> ```

### Atualizar uma VPS existente

Recrie os serviços com `up -d --build` usando o mesmo projeto Compose. Os volumes do Docker interno, do diário do executor e da chave de host SSH continuam vinculados a esse projeto. As chaves privada e pública que já funcionavam podem ser reutilizadas. Use os caminhos em que elas já estão salvas e passe `teraploy` como usuário do SSH.

Em uma VM Vagrant que já tenha dados, execute `vagrant reload` para atualizar o diretório compartilhado. Instâncias criadas antes da renomeação podem ainda usar o identificador Compose legado `terabits-vps`; mantenha esse identificador ao recriar os serviços para reutilizar os volumes existentes. Confirme o nome com `docker compose ls` dentro da VM. Para essas instâncias, execute

```powershell
vagrant ssh -c "cd /srv/teraploy-vps && VPS_BIND_ADDR=0.0.0.0 docker compose -p terabits-vps up -d --build"
```

Inclua `-f docker-compose.yml -f docker-compose.worker.yml` para ativar a automação. Mantenha três chaves distintas. O arquivo `worker.pub` é da administração do laboratório, `executor.pub` é do comando restrito, e `sftp.pub` autoriza apenas a conta de staging. As privadas ficam no host. Repita o login no GHCR como `teraploy` após a recriação do servidor SSH. Com o volume de host preservado, o arquivo `known_hosts` existente continua válido.

## Validação dos Critérios de Aceite (PowerShell / Windows)

1. **Capturar chave de host (`known_hosts`) diretamente do container e testar conexão por chave:**
   *(A captura direta evita o bug do `ssh-keyscan.exe` antigo do Windows com OpenSSH 9.7 e grava em ASCII fora do repositório.)*
   ```powershell
   $pub = (vagrant ssh -c "docker exec teraploy-vps-ssh cat /etc/ssh/host_keys/ssh_host_ed25519_key.pub" 2>$null).Trim()
   "[127.0.0.1]:2222 $pub" | Out-File -Encoding ascii "$HOME\.ssh\teraploy\known_hosts"

   ssh -p 2222 -i "$HOME\.ssh\teraploy\worker" -o StrictHostKeyChecking=yes -o UserKnownHostsFile="$HOME\.ssh\teraploy\known_hosts" teraploy@127.0.0.1 "docker info --format '{{.Name}} | {{.ServerVersion}}'"
   ```
   *Resultado esperado:* `vps-dind | 27.x.x`.

2. **Confirmar que chave de host divergente interrompe a conexão:**
   ```powershell
   "[127.0.0.1]:2222 $((Get-Content .\keys\worker.pub).Trim())" | Out-File -Encoding ascii "$HOME\.ssh\teraploy\known_hosts_falso"
   ssh -p 2222 -i "$HOME\.ssh\teraploy\worker" -o StrictHostKeyChecking=yes -o UserKnownHostsFile="$HOME\.ssh\teraploy\known_hosts_falso" teraploy@127.0.0.1 "docker ps"
   Remove-Item "$HOME\.ssh\teraploy\known_hosts_falso"
   ```
   *Resultado esperado:* o OpenSSH aborta com `REMOTE HOST IDENTIFICATION HAS CHANGED!` / `Host key verification failed.`.

3. **Confirmar bloqueio de senha e `root`:**
   ```powershell
   ssh -o PubkeyAuthentication=no -o StrictHostKeyChecking=yes -o UserKnownHostsFile="$HOME\.ssh\teraploy\known_hosts" -p 2222 teraploy@127.0.0.1
   ssh -i "$HOME\.ssh\teraploy\worker" -o StrictHostKeyChecking=yes -o UserKnownHostsFile="$HOME\.ssh\teraploy\known_hosts" -p 2222 root@127.0.0.1
   ```
   *Resultado esperado:* `Permission denied (publickey).` em ambos.

4. **Testar o staging do worker.**
   Use a chave SFTP com `teraploy` na porta `2223` e um arquivo fictício UTF-8 com final de linha LF. Faça upload com sufixo `.part` e renomeie para `/incoming/<project>-<operation>.env`. Confira o diretório `0700` e o arquivo `0600` antes do rename. Os identificadores são UUIDs e correspondem ao pedido `publish`. Confirme a recusa da chave de comando na porta SFTP e da chave SFTP na porta SSH, e a limpeza do arquivo após consumo.

5. **Comprovar isolamento (RNF08) e portas restritas a loopback:**
   ```powershell
   # Confirmar portas 2222 e 4000-4020 escutando apenas em 127.0.0.1
   netstat -ano | Select-String ":2222 |:4000 |:4001 |:4020 "

   # Confirmar ausência de /var/run/docker.sock e sem rota ao PostgreSQL (5432) de dentro de um container no DinD
   ssh -p 2222 -i "$HOME\.ssh\teraploy\worker" -o StrictHostKeyChecking=yes -o UserKnownHostsFile="$HOME\.ssh\teraploy\known_hosts" teraploy@127.0.0.1 "docker run --rm alpine sh -c 'ls /var/run/docker.sock 2>&1; nc -zv -w 2 10.0.2.2 5432 2>&1 || true'"
   ```
   *Resultado esperado:* apenas `127.0.0.1` no `netstat`, `No such file or directory` para `/var/run/docker.sock` e falha/timeout na porta `5432`.

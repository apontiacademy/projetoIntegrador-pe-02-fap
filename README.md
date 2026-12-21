# Teraploy

O Teraploy é uma plataforma privada de deploy. Uma pessoa autorizada escolhe um repositório e uma branch, publica pelo painel e confere qual versão está no ar.

A API Java 21, as migrations e o [OpenAPI](apps/backend/openapi.json) ficam em `apps/backend`. O painel React e TanStack Start fica em `apps/frontend`. O laboratório de publicação fica em `infra/vps-simulada`.

## 1. Preparar e subir o ambiente

Use Git, PowerShell 7.3 ou superior e Docker Desktop com contêineres Linux. Para o deploy com worker no Windows, use Docker Compose 2.24.4 ou superior. Execute os comandos na raiz do repositório. Para uma instalação nova, use `develop` atualizada. Java e Node são instalados nas imagens durante o build.

```powershell
.\scripts\init-local.ps1
$env:GIT_SHA = (git rev-parse HEAD).Trim()
```

O script cria o `.env` e preenche a senha do PostgreSQL e as chaves da API. No `.env`, adicione `APP_ORIGIN=http://127.0.0.1:8080`, sem barra final. Este roteiro usa `127.0.0.1` no navegador e no callback OAuth. Se optar por `localhost`, use esse endereço também na origem e no callback.

```powershell
docker compose up -d --build --wait --wait-timeout 180
docker compose ps
Invoke-RestMethod http://127.0.0.1:3000/api/v1/health/ready
Invoke-RestMethod http://127.0.0.1:8080/api/v1/health/ready
Invoke-RestMethod http://127.0.0.1:8080/health
```

Avance quando PostgreSQL, API e painel aparecerem como `healthy`. Os três endpoints devem retornar `status: ok`. O último também retorna o SHA do build. O Flyway aplica as migrations. Preserve o `.env` fora do Git e mantenha o mesmo projeto Compose para reutilizar o banco e o 2FA. O nome padrão do projeto é `teraploy`. Se a instalação usou `-p`, repita o mesmo nome em todos os comandos, inclusive no bootstrap.

Com a API ativa na porta `3000`, a documentação interativa OpenAPI 3 (Swagger UI) fica disponível em `http://127.0.0.1:3000/swagger-ui.html` (JSON em `http://127.0.0.1:3000/v3/api-docs`), controlada por `SWAGGER_ENABLED` (`true` por padrão). Veja o roteiro de execução e teste autenticado no [README do backend](apps/backend/README.md#6-acessar-e-testar-a-api-pelo-swagger-ui-openapi-3).

## 2. Criar a credencial do primeiro administrador

Com o Compose saudável, escolha um e-mail válido e uma senha de 12 a 128 caracteres. O comando temporário usa o banco já iniciado. A senha é solicitada no terminal e fica fora do `.env`.

```powershell
$env:BOOTSTRAP_ADMIN_EMAIL = Read-Host 'E-mail do administrador'
try {
    $env:BOOTSTRAP_ADMIN_PASSWORD = Read-Host 'Senha inicial (12 a 128 caracteres)' -MaskInput
    docker compose run --rm --no-deps -e BOOTSTRAP_ADMIN_EMAIL -e BOOTSTRAP_ADMIN_PASSWORD api --teraploy.bootstrap=true --server.port=0
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao criar o administrador.' }
} finally {
    Remove-Item Env:BOOTSTRAP_ADMIN_PASSWORD, Env:BOOTSTRAP_ADMIN_EMAIL -ErrorAction SilentlyContinue
}
```

Se aparecer **Bootstrap já executado**, entre com a credencial do ADMIN original. Se você esperava um banco novo, confirme o projeto com `docker compose ls -a`. Repetir o comando preserva a conta e a senha existentes.

## 3. Cadastrar e testar o 2FA

1. Abra o [painel local](http://127.0.0.1:8080/) e entre com a credencial inicial.
2. Em **Verificação em duas etapas**, escaneie o QR code no aplicativo autenticador. Para cadastro manual, use a chave exibida e o modo TOTP. Informe o código de seis dígitos e confirme.
3. Guarde os códigos de recuperação em local privado e selecione **Guardei os códigos**. Confirme que **Projetos** e **Administração** estão acessíveis.
4. Clique em **Sair**. Abrir [Projetos](http://127.0.0.1:8080/projetos) deve levar ao login. A consulta sem sessão a [`/api/v1/auth/me`](http://127.0.0.1:8080/api/v1/auth/me) deve retornar `401`.
5. Entre novamente e use um novo código do mesmo autenticador. Se o código anterior ainda estiver visível, aguarde a próxima janela de 30 segundos. Se o desafio expirar, selecione **Recomeçar**.

## 4. Rodar os testes locais

Para testar a API, instale JDK 21, configure `JAVA_HOME` e mantenha o Docker ativo. O script usa um PostgreSQL descartável e grava os relatórios em `apps/backend/target/surefire-reports`.

```powershell
java -version
.\scripts\verify-java.ps1
```

Para testar o painel no host, use Node.js 24 com npm. Execute o bloco a partir da raiz.

```powershell
node --version
npm --version
Push-Location apps/frontend
try {
    npm ci --no-audit --no-fund
    if ($LASTEXITCODE -ne 0) { throw 'Falha na instalação das dependências.' }
    npm run lint
    if ($LASTEXITCODE -ne 0) { throw 'Falha no lint.' }
    npm run api:types
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao gerar os tipos OpenAPI.' }
    git diff --exit-code -- src/api/schema.d.ts
    if ($LASTEXITCODE -ne 0) { throw 'Os tipos gerados divergem dos tipos versionados.' }
    npm run typecheck
    if ($LASTEXITCODE -ne 0) { throw 'Falha na verificação de tipos.' }
    npm test
    if ($LASTEXITCODE -ne 0) { throw 'Falha nos testes do painel.' }
} finally {
    Pop-Location
}
```

## 5. Configurar OAuth, convidar o Developer e conectar repositórios

1. Registre uma [OAuth App do GitHub](https://docs.github.com/en/apps/oauth-apps/building-oauth-apps/creating-an-oauth-app) com `http://127.0.0.1:8080/` em **Homepage URL** e **Authorization callback URL**. Preencha `GITHUB_CLIENT_ID` e `GITHUB_CLIENT_SECRET` no `.env`.
2. Para enviar convites pela Brevo, preencha as variáveis abaixo com o usuário SMTP, uma chave SMTP e um remetente verificado. O TOTP funciona sem SMTP. Para usar 2FA por e-mail, configure também `MFA_EMAIL_FROM` ou `INVITE_FROM`. [Relay SMTP](https://help.brevo.com/hc/en-us/articles/360001005870-SMTP-relay) · [Chaves SMTP](https://help.brevo.com/hc/en-us/articles/7959631848850-Create-and-manage-your-SMTP-keys)
3. Aplique o `.env` com `docker compose up -d --no-deps --force-recreate --wait api`. Se o worker já estiver ativo, use os mesmos arquivos Compose da etapa 6.
4. Como ADMIN, crie uma equipe em **Administração**. Em **Equipe → Convidar integrante**, selecione **Developer** e envie para um e-mail verificado no GitHub. Para testar o vínculo automático, use um e-mail ainda sem conta no Teraploy. Se o painel entregar um link em vez de enviar o e-mail, compartilhe-o em privado. O convite expira em 24 horas.
5. Abra o convite em outro perfil do navegador e selecione **Continuar com GitHub**. Autorize a conta que confirma o e-mail convidado, conclua o 2FA e confira nome, e-mail e vínculo em **Contas vinculadas**.
6. Como ADMIN, confirme que o Developer tem `project.write` e `deploy.run` na equipe de teste. Na sessão do Developer, clique em **Conectar repositórios** e aceite o consentimento do catálogo. Se os privados da organização não aparecerem, aprove a OAuth App como owner e volte ao painel para **Renovar acesso aos repositórios**. [Aprovação de OAuth Apps na organização](https://docs.github.com/en/organizations/managing-oauth-access-to-your-organizations-data/approving-oauth-apps-for-your-organization)

```dotenv
SMTP_HOST=smtp-relay.brevo.com
SMTP_PORT=587
SMTP_USER=<usuario-smtp>
SMTP_PASSWORD=<chave-smtp>
INVITE_FROM=<remetente-verificado>
MFA_EMAIL_FROM=<remetente-verificado>
```

Para habilitar também o GitLab, insira `GITLAB_CLIENT_ID` e `GITLAB_CLIENT_SECRET` no `.env`, com callback `http://127.0.0.1:8080/?provider=gitlab` e escopos `openid`, `profile` e `email`. O deploy deste roteiro usa GitHub. [Registro de aplicações no GitLab](https://docs.gitlab.com/integration/oauth_provider/)

## 6. Preparar a VPS local e ativar o worker

A VPS usa SSH em `2222`, SFTP em `2223` e portas HTTP `4000–4020`. O roteiro abaixo usa Docker Desktop para desenvolvimento. Para a demonstração oficial, a decisão D07 prevê uma VM Vagrant com VirtualBox para isolar o Docker da VPS.

### Gerar as chaves e iniciar a VPS

Use três pares distintos. A chave administrativa fica fora do repositório. As chaves do executor e do SFTP são geradas diretamente em um volume Linux para preservar o modo `0600` e o acesso pelo UID `10001`. Somente as públicas vão para o repositório local. Se já usa outro conjunto de chaves e arquivos Compose, preserve a configuração que funciona em vez de gerar outra.

```powershell
$labKeys = Join-Path $HOME '.ssh/teraploy'
$publicKeys = 'infra/vps-simulada/keys'
New-Item -ItemType Directory -Force $labKeys, $publicKeys | Out-Null
$adminKey = Join-Path $labKeys 'worker'
if (-not (Test-Path -LiteralPath $adminKey)) {
    ssh-keygen -t ed25519 -f $adminKey -C 'teraploy-lab-admin'
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao gerar a chave administrativa.' }
}
Copy-Item -LiteralPath "$adminKey.pub" -Destination "$publicKeys/worker.pub"

$workerVolume = 'teraploy_worker_ssh_local'
docker volume create $workerVolume
$keyMount = "type=volume,source=$workerVolume,target=/keys"
docker run --rm --mount $keyMount alpine:3.22 sh -ec '
    apk add --no-cache openssh-keygen
    umask 077
    for key in key sftp_key; do
        test -f "/keys/$key" || ssh-keygen -q -t ed25519 -N "" -f "/keys/$key"
        chown 10001:10001 "/keys/$key"
        chmod 600 "/keys/$key"
    done
'
if ($LASTEXITCODE -ne 0) { throw 'Falha ao gerar as chaves do worker.' }
foreach ($key in @{ 'key' = 'executor'; 'sftp_key' = 'sftp' }.GetEnumerator()) {
    $pub = docker run --rm --network none --mount "$keyMount,readonly" alpine:3.22 cat "/keys/$($key.Key).pub"
    if ($LASTEXITCODE -ne 0 -or $pub -notmatch '^ssh-ed25519 ') { throw 'Chave pública inválida.' }
    Set-Content "$publicKeys/$($key.Value).pub" -Value $pub -Encoding ascii
}

$vpsCompose = @('-f', 'infra/vps-simulada/docker-compose.yml', '-f', 'infra/vps-simulada/docker-compose.worker.yml')
docker compose @vpsCompose up -d --build
docker compose @vpsCompose ps
docker exec -u teraploy teraploy-vps-ssh docker info --format '{{.Name}} | {{.ServerVersion}}'
```

Se `docker info` falhar logo após a subida, aguarde a inicialização dos certificados TLS e repita. Para usar Vagrant, reserve as mesmas portas para a VM em vez de subir os contêineres da VPS diretamente no Docker Desktop:

```powershell
Push-Location infra/vps-simulada
vagrant up
vagrant ssh -c "cd /srv/teraploy-vps && VPS_BIND_ADDR=0.0.0.0 docker compose -f docker-compose.yml -f docker-compose.worker.yml up -d --build"
Pop-Location
```

### Fixar a chave de host e subir o worker

No Docker Desktop, leia a chave pública pelo console do contêiner confiável. Para Vagrant, substitua a primeira linha por `$hostKey = vagrant ssh -c "docker exec teraploy-vps-ssh cat /etc/ssh/host_keys/ssh_host_ed25519_key.pub"`, executada a partir de `infra/vps-simulada`. Mantenha no `known_hosts` o mesmo endereço que a API usa em `VPS_HOST`.

```powershell
$hostKey = docker exec teraploy-vps-ssh cat /etc/ssh/host_keys/ssh_host_ed25519_key.pub
if ($LASTEXITCODE -ne 0 -or $hostKey -notmatch '^ssh-ed25519 ') { throw 'Chave de host ausente ou inválida.' }
@("[host.docker.internal]:2222 $hostKey", "[host.docker.internal]:2223 $hostKey") |
    docker run --rm -i --network none --mount $keyMount alpine:3.22 sh -ec 'tr -d "\r" > /keys/known_hosts; chown 10001:10001 /keys/known_hosts; chmod 600 /keys/known_hosts'
if ($LASTEXITCODE -ne 0) { throw 'Falha ao preparar o known_hosts.' }
```

No `.env` da raiz, configure os valores abaixo. Os três caminhos `VPS_*_FILE` preenchem a interpolação obrigatória do Compose. O override em seguida substitui os binds pelo volume que contém os arquivos.

```dotenv
VPS_HOST=host.docker.internal
VPS_PORT=2222
VPS_SFTP_PORT=2223
VPS_PUBLIC_ORIGIN=http://127.0.0.1
VPS_KEY_FILE=./.local-worker/key
VPS_SFTP_KEY_FILE=./.local-worker/sftp_key
VPS_HOSTS_FILE=./.local-worker/known_hosts
```

```powershell
$workerOverride = Join-Path $labKeys 'compose.worker.local.yaml'
@'
services:
  api:
    volumes: !override
      - type: volume
        source: worker_ssh_local
        target: /run/worker
        read_only: true
volumes:
  worker_ssh_local:
    external: true
    name: teraploy_worker_ssh_local
'@ | Set-Content -LiteralPath $workerOverride -Encoding utf8

$env:GIT_SHA = (git rev-parse HEAD).Trim()
$controlCompose = @('-f', 'compose.yaml', '-f', 'compose.worker.yaml', '-f', $workerOverride)
docker compose @controlCompose config --quiet
if ($LASTEXITCODE -ne 0) { throw 'Configuração do worker inválida.' }
docker compose @controlCompose up -d --build --wait --wait-timeout 180
docker compose @controlCompose exec -T api sh -ec 'test "$TERAPLOY_WORKER_ENABLED" = true; test -r /run/worker/key; test -r /run/worker/sftp_key; test -r /run/worker/known_hosts; nc -z -w 3 "$VPS_HOST" "$VPS_PORT"; nc -z -w 3 "$VPS_HOST" "$VPS_SFTP_PORT"'
```

O último comando deve terminar com código zero. Confira o host, as portas e o nome do volume se falhar. Continue usando o mesmo conjunto de arquivos Compose quando recriar a API para manter o worker habilitado.

## 7. Liberar o push do workflow e o pull da VPS

1. Confirme que `.github/workflows/deploy.yml` está na branch padrão e em `develop`. Neste roteiro, `develop` contém o código em `apps/frontend` que será publicado.
2. No GitHub, abra **Teraploy → Packages → projeto-integrador-terabits → Package settings → Manage Actions access**. Conceda **Write** ao repositório `Teraploy/projeto-integrador-Terabits` e mantenha o pacote privado. Se o pacote ainda não existir, confira se a política da organização permite criar pacotes privados. [Acesso de Actions ao pacote](https://docs.github.com/en/packages/learn-github-packages/configuring-a-packages-access-control-and-visibility#github-actions-access-for-packages-scoped-to-organizations)
3. Crie um token clássico com `read:packages` em uma conta com leitura do pacote privado. Autorize SSO se exigido. O workflow usa seu próprio `GITHUB_TOKEN` para publicar e a VPS usa o token de leitura para baixar a imagem. [Autenticação no GHCR](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry#authenticating-to-the-container-registry)

```powershell
$githubUser = Read-Host 'Usuário do GitHub'
$ghcrToken = Read-Host 'Token do GHCR com read:packages' -MaskInput
try {
    $ghcrToken | docker exec -i -u teraploy teraploy-vps-ssh docker login ghcr.io --username $githubUser --password-stdin
    if ($LASTEXITCODE -ne 0) { throw 'Falha na autenticação da VPS no GHCR.' }
} finally {
    Remove-Variable ghcrToken -ErrorAction SilentlyContinue
}
```

A saída esperada é `Login Succeeded`. No Vagrant, execute `docker exec -it -u teraploy teraploy-vps-ssh docker login ghcr.io` dentro da sessão `vagrant ssh` e informe o token no prompt. Repita o login quando o servidor SSH da VPS for recriado.

## 8. Aprovar a branch e iniciar o primeiro deploy

1. Como **Developer**, selecione a equipe de teste no [painel local](http://127.0.0.1:8080/). Em **Repositórios → Organizações**, procure `Teraploy/projeto-integrador-Terabits`. A busca filtra a página exibida, então use **Próxima** se precisar.
2. Clique em **Solicitar habilitação**, selecione `develop` e informe `deploy.yml`. Como ADMIN, abra **Repositórios → Revisar solicitações** e selecione **Aprovar para esta equipe**. Volte ao Developer e confirme a branch na lista de habilitados. Se o repositório já estiver aprovado somente para `main` e o botão de solicitação não aparecer, use uma equipe de teste sem aprovação anterior.
3. Selecione **Usar neste projeto**. Informe um nome, a branch `develop`, a porta interna `8080` e o caminho de saúde `/health`.
4. Abra **Configurar variáveis de ambiente**, adicione `DEMO_MARKER=TB031` e use **Concluir configuração**. O painel exige pelo menos uma variável no cadastro. Você pode informá-la manualmente. O `.env` da raiz contém os segredos do Compose e fica no ambiente local.
5. Clique em **Salvar e fazer deploy**. No **Histórico de deploys**, guarde o ID da operação. O `statusUrl` vem na resposta `202` do pedido de deploy. Se a publicação falhar após salvar o projeto, abra o mesmo projeto e clique em **Fazer deploy** para criar uma nova operação. Cada operação precisa de um novo run na tentativa 1.

Para também fazer login no painel publicado, defina `TERAPLOY_API_URL` com o endereço da API alcançável de dentro do contêiner na VPS e configure a origem correspondente na API e no callback OAuth. Para validar só o `/health`, o marcador de teste é suficiente.

<a id="painel-na-vps-local"></a>

## 9. Validar o painel na VPS local

1. No **Histórico de deploys**, aguarde `SUCCEEDED` e abra a **Versão ativa**. Confira se o run do GitHub Actions concluiu build, teste de saúde da imagem, Trivy e publicação.
2. Compare o SHA e o digest no painel com o artefato `deployment.json` e a saída do push no Actions.
3. Consulte a URL de **Healthcheck** da operação. A plataforma reserva a porta externa. O `/health` do painel local na porta `8080` informa apenas a versão da plataforma de controle.

```powershell
$healthUrl = Read-Host 'URL de Healthcheck exibida na operação'
Invoke-RestMethod $healthUrl

docker exec -u teraploy teraploy-vps-ssh docker ps --format '{{.ID}} {{.Image}} {{.Ports}}'
$containerId = Read-Host 'ID do contêiner que atende a porta da operação'
docker exec -u teraploy teraploy-vps-ssh docker inspect $containerId --format '{{.Config.Image}}'
docker exec -u teraploy teraploy-vps-ssh docker exec $containerId printenv DEMO_MARKER
```

No Vagrant, rode os comandos `docker exec` dentro da VM. O `/health` deve retornar `status: ok` e `version` igual ao SHA do workflow. A referência `ghcr.io/...@sha256:...` do contêiner deve usar o digest publicado e o marcador deve ser o valor informado no formulário. Registre na [TB-031](https://trello.com/c/V0EaIpeF) a operação, o `statusUrl`, as transições, run e tentativa, SHA, digest, contêiner, porta, resposta do `/health`, marcador e duração. Preserve os segredos fora das evidências.

### Diagnóstico

| Onde parou | O que conferir |
| --- | --- |
| Bootstrap ou login | Projeto Compose, volume, `APP_ORIGIN`, credencial e código TOTP atual. |
| Convite OAuth solicita entrar na conta existente | Para testar vínculo automático, convide um e-mail verificado no GitHub que ainda não esteja cadastrado no Teraploy. Para uma conta existente, entre antes de aceitar o convite e confira o vínculo da identidade em **Contas vinculadas**. |
| Catálogo sem privados da organização | Aprovação da OAuth App pela organização e renovação do consentimento no painel. |
| Operação na fila sem run | Worker ativo, credencial GitHub do Developer e workflow nas duas branches. |
| Build, healthcheck ou Trivy | Abra o passo que falhou no run e corrija a causa antes de criar nova operação. |
| `denied` no push ao GHCR | Papel **Write** do repositório em **Manage Actions access** do pacote privado. |
| Erro de pull, SSH ou SFTP | Leitura do pacote pelo usuário `teraploy`, host, chaves distintas e `known_hosts`. |
| `/health` vazio ou versão diferente | Estado da operação, porta reservada, contêiner e digest executado. |

## Parar e retomar

Use `docker compose stop` na instalação inicial ou `docker compose @controlCompose stop` com o worker habilitado. Para parar a VPS no Docker Desktop, use `docker compose @vpsCompose stop`. Preserve os volumes e o `.env`. Em um novo terminal, reexporte `GIT_SHA` e recrie as listas dos arquivos Compose antes de repetir a subida. A VPS e a plataforma têm projetos e volumes próprios.

## CI, publicação e contribuição

Em PRs para `develop`, a [CI](.github/workflows/CI.yml) verifica Java 21, PostgreSQL, auditoria npm, lint, tipos, testes, Trivy no JAR, Semgrep, Gitleaks e a subida pelo Compose. O [workflow de deploy](.github/workflows/deploy.yml) também verifica a imagem final com Trivy antes do push.

Tags `painel-v*` de commits integrados à `develop` acionam a [publicação da imagem da plataforma](.github/workflows/Publish.yml) em `ghcr.io/teraploy/teraploy-painel`. O primeiro deploy deste roteiro é disparado pelo painel e publica uma imagem do repositório selecionado.

Crie branches no formato `<tipo>/tb-<id>-<descricao-kebab-case>` e use Conventional Commits com o card, por exemplo `feat(auth): [TB-008] implementar login e logout`. Abra a PR para `develop` com **Resumo**, **Task**, **Alterações**, **Validação** e **Revisão**. Vincule a PR ao [quadro do Trello](https://trello.com/b/XW9uYy9z/terabits-plataforma-de-deploy).

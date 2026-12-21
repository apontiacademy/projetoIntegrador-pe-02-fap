# Teraploy API · Backend Java

API REST em **Java 21**, **Spring Boot 3.5**, Spring Security, Spring JDBC, Flyway, PostgreSQL e OpenAPI 3 (`springdoc-openapi`). O contrato versionado do frontend está em `openapi.json`, e a especificação interativa fica disponível no Swagger UI. Todas as rotas da aplicação usam o prefixo `/api/v1`.

Para iniciar PostgreSQL, API e painel juntos, siga o [guia de execução local](../../README.md#1-preparar-e-subir-o-ambiente). Ele reúne o bootstrap, o 2FA, os testes e o primeiro deploy. As etapas abaixo servem para desenvolver ou diagnosticar a API isolada.

## Executar a API isoladamente no Windows

Tenha o **JDK 21** e o **Docker Desktop** instalados. O Maven Wrapper vem no projeto. Abra o PowerShell na pasta que contém o `pom.xml`.

### 1. Conferir Java e iniciar PostgreSQL

```powershell
java -version
javac -version
docker compose up -d --wait
```

O Compose inicia o PostgreSQL de desenvolvimento em `127.0.0.1:55432`, com banco `teraploy`, usuário `teraploy` e senha local `teraploy_local`. A API aplica as migrations do Flyway quando inicia.

### 2. Configurar o ambiente e compilar

No mesmo PowerShell, rode o bloco uma vez para o banco recém-criado. Anote as chaves em um local privado e reutilize os mesmos valores quando reabrir o terminal. Regenerar a chave de cifra impede a leitura das variáveis e seeds de MFA já armazenadas no banco.

```powershell
function New-TeraployKey {
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return ([BitConverter]::ToString($bytes)).Replace('-', '').ToLowerInvariant()
}

$env:APP_SIGNING_KEY = New-TeraployKey
$env:APP_ENCRYPTION_KEY = New-TeraployKey
$env:APP_ORIGIN = 'http://localhost:3000'
$env:LOCAL_HTTP = 'true'

.\mvnw.cmd clean verify
```

Opcionalmente, abra a pasta no IntelliJ como projeto Maven e selecione JDK 21 no **Project SDK** e no **Maven Runner**. Na configuração de execução da classe `TeraployApplication`, informe as mesmas variáveis de ambiente. O perfil de desenvolvimento aceita HTTP apenas em loopback.

### 3. Criar o primeiro administrador

No mesmo terminal:

```powershell
$env:BOOTSTRAP_ADMIN_EMAIL = Read-Host 'E-mail do administrador'
try {
    $env:BOOTSTRAP_ADMIN_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'Senha inicial' -AsSecureString)).Password
    java -jar target/teraploy-api-0.1.0.jar --teraploy.bootstrap=true --server.port=0
} finally {
    Remove-Item Env:BOOTSTRAP_ADMIN_EMAIL, Env:BOOTSTRAP_ADMIN_PASSWORD -ErrorAction SilentlyContinue
}
```

O bootstrap usa a migration, verifica se o banco está vazio, cria o ADMIN inicial e encerra. Repetir o comando preserva a conta existente. O primeiro login pede cadastro de TOTP em um aplicativo autenticador.

### 4. Subir e conferir a API

```powershell
java -jar target/teraploy-api-0.1.0.jar
```

Em outro terminal:

```powershell
Invoke-RestMethod http://localhost:3000/api/v1/health/ready
```

A resposta esperada é `{"status":"ok"}`. Use uma base nova para esta versão Java. A configuração fica em `src/main/resources/application.yml`. Use `DATABASE_URL` como URL **JDBC**, por exemplo `jdbc:postgresql://127.0.0.1:55432/teraploy`, e `DATABASE_USER` e `DATABASE_PASSWORD` para trocar as credenciais do banco. Para HTTPS, use a origem HTTPS exata em `APP_ORIGIN` e desative `LOCAL_HTTP`.

### 5. Testar a senha pela API isolada (opcional)

Use esta verificação no PowerShell 7 depois que a rota de prontidão responder com `ok`. Use uma conta criada no **mesmo banco** da API em execução. O banco de `apps/backend` é separado do Compose da raiz. Se você alterou `APP_ORIGIN`, use seu valor exato, sem barra final.

Abra outro terminal, ajuste a origem e execute o bloco inteiro. No campo de usuário, informe o e-mail cadastrado. Evite salvar a senha no script ou colar dados da sessão em tickets e PRs.

```powershell
$baseTeraploy = 'http://localhost:3000/api/v1'
$origemTeraploy = 'http://localhost:3000'

$loginTeraploy = $null
try {
    $credencialTeraploy = Get-Credential -Message 'Informe o e-mail e a senha do Teraploy'
    if (-not $credencialTeraploy) { throw 'Login cancelado.' }

    $contextoTeraploy = Invoke-RestMethod "$baseTeraploy/auth/context" -SessionVariable sessaoTeraploy -ErrorAction Stop
    $pedidoTeraploy = @{
        Uri = "$baseTeraploy/auth/login"
        Method = 'Post'
        WebSession = $sessaoTeraploy
        Headers = @{
            Origin = $origemTeraploy
            'X-CSRF-Token' = $contextoTeraploy.csrfToken
        }
        ContentType = 'application/json; charset=utf-8'
        Body = @{
            email = $credencialTeraploy.UserName.Trim()
            password = $credencialTeraploy.GetNetworkCredential().Password
        } | ConvertTo-Json -Compress
        ErrorAction = 'Stop'
    }
    $loginTeraploy = Invoke-RestMethod @pedidoTeraploy
    $loginTeraploy | Select-Object step, setupRequired
} finally {
    Remove-Variable credencialTeraploy, pedidoTeraploy, contextoTeraploy -ErrorAction SilentlyContinue
}
```

| Resultado | Próximo passo |
| --- | --- |
| `mfa` e `setupRequired = True` | A senha foi aceita. Cadastre o autenticador e confirme o primeiro código. |
| `mfa` e `setupRequired = False` | A senha foi aceita. Valide o segundo fator já configurado. |

Em caso de `mfa`, o login ainda está em andamento. Siga a seção **Integração com o painel** usando `$loginTeraploy.challenge` em até cinco minutos. Antes da próxima requisição de escrita, renove o contexto com a mesma sessão e use o novo `csrfToken`.

```powershell
$contextoTeraploy = Invoke-RestMethod "$baseTeraploy/auth/context" -WebSession $sessaoTeraploy
```

Se receber `403 CSRF_INVALID`, confira a origem e execute novamente o bloco inteiro para obter um cookie e um token correspondentes. Para `401 INVALID_CREDENTIALS`, confira as credenciais e se a conta está ativa no banco da API em execução.

### 6. Acessar e testar a API pelo Swagger UI (OpenAPI 3)

A documentação interativa OpenAPI 3 é gerada via `springdoc-openapi` (`OpenApiConfig.java`) e vem habilitada por padrão pela propriedade `springdoc.*.enabled` controlada por `SWAGGER_ENABLED` (`true` por padrão em `src/main/resources/application.yml`). Para desabilitar em ambientes produtivos, defina `$env:SWAGGER_ENABLED = 'false'` antes de subir a API.

Com a API em execução na porta padrão `3000` (etapa 4, ou via `.\mvnw.cmd spring-boot:run`), acesse:

| Recurso | URL local |
| --- | --- |
| Swagger UI | `http://localhost:3000/swagger-ui.html` (redireciona para `/swagger-ui/index.html`) |
| OpenAPI JSON | `http://localhost:3000/v3/api-docs` |

No `SecurityFilterChain`, somente requisições `GET` em `/v3/api-docs/**`, `/swagger-ui/**` e `/swagger-ui.html` são liberadas sem sessão. As rotas públicas `GET /api/v1/health/live`, `GET /api/v1/health/ready` e `GET /api/v1/auth/context` podem ser executadas imediatamente pelo botão **Try it out → Execute**.

#### Autenticar a aba do Swagger UI para testar rotas protegidas

A autenticação da API usa cookie de sessão `HttpOnly` (`teraploy_session` em HTTP local ou `__Host-teraploy_session` em HTTPS), proteção CSRF (`X-CSRF-Token` + `Origin`) nas mutações e 2FA obrigatório — não JWT/Bearer. Por isso, para executar endpoints protegidos como `GET /api/v1/admin/users` ou `GET /api/v1/auth/me` diretamente no Swagger UI:

1. Garanta que o administrador inicial já foi criado no banco (etapa 3) e que `APP_ORIGIN` corresponde exatamente ao endereço aberto no navegador (`http://localhost:3000` na execução isolada).
2. Abra `http://localhost:3000/swagger-ui/index.html`, pressione `F12` e vá na aba **Console**.
3. Execute o primeiro bloco (substituindo pelo e-mail e senha do administrador) para obter o contexto CSRF, autenticar a senha e — no primeiro acesso (`setupRequired: true`) — gerar o segredo TOTP:

```js
{
  const c1 = await fetch('/api/v1/auth/context').then(r => r.json());
  const l = await fetch('/api/v1/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-CSRF-Token': c1.csrfToken },
    body: JSON.stringify({ email: 'admin@teraploy.local', password: '<senha-do-admin>' })
  }).then(r => r.json());
  window._challenge = l.challenge;

  if (l.setupRequired) {
    const c2 = await fetch('/api/v1/auth/context').then(r => r.json());
    const s = await fetch('/api/v1/auth/mfa/setup', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-CSRF-Token': c2.csrfToken },
      body: JSON.stringify({ challenge: window._challenge })
    }).then(r => r.json());
    console.log('SECRET TOTP:', new URL(s.otpauthUri).searchParams.get('secret'));
  } else {
    console.log('TOTP já configurado; avance para /auth/mfa/verify.');
  }
}
```

4. Se exibiu `SECRET TOTP`, cadastre essa chave no aplicativo autenticador (modo TOTP). Em seguida, em até 5 minutos, informe o código de 6 dígitos no bloco abaixo (use `/api/v1/auth/mfa/confirm` no primeiro acesso ou `/api/v1/auth/mfa/verify` nos acessos seguintes):

```js
{
  const c3 = await fetch('/api/v1/auth/context').then(r => r.json());
  const res = await fetch('/api/v1/auth/mfa/confirm', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-CSRF-Token': c3.csrfToken },
    body: JSON.stringify({ challenge: window._challenge, code: '<codigo-6-digitos>' })
  }).then(r => r.json());
  console.log(res);
}
```

5. Ao receber `{ step: "authenticated" }`, o navegador grava automaticamente o cookie `teraploy_session` nessa aba. Volte à interface do Swagger UI e execute normalmente as rotas `GET` protegidas via **Try it out → Execute**, como `GET /api/v1/admin/users`, `GET /api/v1/auth/me`, `GET /api/v1/teams`, `GET /api/v1/projects` e `GET /api/v1/audit`.

| Resultado | Ação |
| --- | --- |
| `401 UNAUTHENTICATED` no Swagger UI | A aba ainda não possui sessão ativa ou expirou (prazo ocioso de 30 min / absoluto de 8 h). |
| `401 INVALID_CREDENTIALS` em `/mfa/confirm` | O desafio de 5 minutos expirou ou o código TOTP mudou de janela; execute o passo 3 novamente. |
| `403 CSRF_INVALID` em mutações | Confira se `APP_ORIGIN` coincide com a URL exata da aba (`http://localhost:3000` vs `http://127.0.0.1:3000`) e renove `/auth/context`. |

Evite incluir senhas reais, segredos TOTP ou códigos de recuperação em capturas de tela, tickets ou PRs.

## Estrutura do código

| Área | Arquivo | Responsabilidade |
| --- | --- | --- |
| HTTP | `AuthController.java`, `TeamsController.java`, `ProjectsController.java` | Rotas, DTOs em records, Bean Validation, status HTTP e cabeçalhos. |
| Identidade | `AuthService.java`, `SecuritySupport.java` | Login, MFA, convites, redefinição, cookies, autorização e contexto CSRF. |
| Criptografia | `Crypto.java` | Tokens aleatórios, HMAC, AES-GCM e TOTP. |
| Equipes | `TeamsService.java` | Perfis, vínculo, delegação, governança de repositórios e auditoria. |
| Projetos | `ProjectsService.java` | Projeto, porta externa, revisão, variáveis e enfileiramento. |
| Banco | `Db.java`, `db/migration/V1__estrutura_inicial.sql` | SQL parametrizado, transações, chaves estrangeiras, índices e restrições. |
| Execução | `DeploymentWorker.java`, `RuntimeAdapter.java` | Lease, revalidação de permissões, transições e contrato do executor. |
| OpenAPI | `OpenApiConfig.java` | Metadados OpenAPI 3 (`springdoc-openapi`) e esquemas de cookie de sessão para o Swagger UI. |
| Erros | `Api.java` | Resposta padronizada com `code`, `message` e `requestId`. |

**Por que Spring JDBC?** A API depende de operações específicas do PostgreSQL, como reserva de portas, índices parciais, lock transacional, snapshots JSONB e claim de jobs com `SKIP LOCKED`. Com SQL parametrizado, essas garantias ficam visíveis nas migrations e nos serviços. A implementação de laboratório usa um lock transacional compartilhado entre as instâncias para alterações do plano de controle. O worker faz a chamada externa fora dessa transação.

### Como cada ação passa pelas camadas

```mermaid
flowchart TD
    H["Requisição HTTP"] --> F["Filtro Spring Security"]
    F --> O{"Origem, CSRF e sessão válidos?"}
    O -->|"Falha"| E["Erro HTTP com requestId"]
    O -->|"Sucesso"| C["Controller e DTO"]
    C --> S["Serviço valida escopo e regra de negócio"]
    S --> D["Spring JDBC executa SQL no PostgreSQL"]
```

| Regra | Implementação |
| --- | --- |
| Sessão | Token aleatório de 32 bytes no cookie. O banco guarda SHA-256 do token. Expiração absoluta de 8 h e prazo ocioso de 30 min. Em HTTPS, cookie com `Secure`, `HttpOnly`, `SameSite=Lax`, `Path=/` e sem `Domain`. |
| Senhas | Argon2id com salt de 16 bytes, 19 MiB, 2 iterações e paralelismo 1. |
| CSRF | O servidor assina o token vinculado ao cookie de contexto e à sessão atual. Mutações exigem o cabeçalho e `Origin` igual a `APP_ORIGIN`. |
| MFA | Todas as contas passam por um segundo fator após senha, GitHub ou GitLab. O desafio vale 5 minutos. TOTP tem passo de 30 segundos, seed cifrada e códigos de recuperação de uso único. Com SMTP, contas com e-mail verificado na ativação via OAuth e sem TOTP podem usar um código de e-mail de uso único. |
| Permissões | ADMIN é global. Developer e Viewer são papéis por equipe. O líder só delega as próprias capacidades operacionais que estão dentro do teto concedido pelo ADMIN. |
| Auditoria | Login, mudanças de delegação, convites e mudanças de projetos/operações geram eventos. A migration bloqueia UPDATE e DELETE na tabela de eventos. |
| Variáveis | AES-256-GCM com verificação de integridade vinculada ao ID do projeto, chave da variável e revisão. Listagem devolve nomes e datas. |
| Revisão | Projeto e variáveis compartilham a revisão. Mutações de configuração exigem o `If-Match` correspondente. |
| Idempotência | A chave é vinculada à pessoa e à ação. O serviço guarda uma impressão HMAC do pedido. Repetir chave e conteúdo recupera o resultado existente. Conteúdo diferente gera `409`. |
| Fila | Pedido, snapshot cifrado, job e auditoria são gravados em uma transação. O PostgreSQL limita a uma operação pendente por projeto. |

## Integração com o painel

Configure React e API na mesma origem. Com Vite, se a origem do navegador for `http://localhost:5173`, configure `APP_ORIGIN` com esse valor e faça proxy de `/api` para o Spring Boot, preservando o cabeçalho `Origin`. Use URLs relativas no React.

| Ação | Requisição |
| --- | --- |
| Abrir o login | `GET /auth/context` devolve `csrfToken`. Guarde em memória. |
| Enviar senha | `POST /auth/login` recebe `{email,password}`. Toda mutação recebe `X-CSRF-Token`. |
| Cadastrar TOTP | Após `step: "mfa"`, renove o contexto. Envie `{challenge}` a `POST /auth/mfa/setup`. Importe a URI no autenticador e envie `{challenge,code}` a `POST /auth/mfa/confirm`. Os códigos de recuperação só aparecem na confirmação inicial. |
| Validar TOTP já cadastrado | Envie `{challenge,code}` a `POST /auth/mfa/verify`. O código pode ser TOTP ou um código de recuperação. Após obter sessão, renove o contexto. |
| Perfil e saída | `GET /auth/me` mostra identidade e permissões após o 2FA. Quando o convite GitHub importa o nome do perfil, ele aparece em `user.displayName`. `POST /auth/logout` encerra a sessão. |
| Convidar alguém | ADMIN chama `POST /teams` e `POST /admin/invitations`. A pessoa convidada recebe o link de forma privada. A tela lê o fragmento `#token=...`, remove-o da URL e envia `{token,password}` a `POST /auth/invitations/accept`. |
| Redefinir senha | ADMIN emite token por `POST /admin/users/:id/password-reset`. A confirmação em `POST /auth/password-reset/confirm` recebe `{token,password}` e revoga as sessões da conta. |
| Listar repositórios e criar aplicação | ADMIN aprova e vincula o repositório. O formulário chama `GET /github/repositories?teamId=...` e usa o ID na criação do projeto. |
| Editar | Leia o `ETag` no detalhe ou nas variáveis. Envie o valor no `If-Match` para atualização de projeto, alteração de variável, exclusão ou rollback. |
| Solicitar execução | Gere uma `Idempotency-Key` para criar projeto, fazer deploy, pedir rollback ou excluir. Use a mesma chave ao repetir o mesmo pedido. Uma resposta `202` traz a URL em `statusUrl`. |

**Estados do worker.** Um job parte de `QUEUED`, recebe lease e fica `RUNNING`. Se o executor confirmar o resultado, o worker persiste `SUCCEEDED` ou `FAILED`. Uma falha de transporte ou lease expirado leva a `RECONCILING`, com consulta ao estado do executor. A publicação anterior continua registrada como ativa até haver evidência da troca. A exclusão libera a porta após confirmação de remoção pelo executor.

## Contrato do deploy

### Consultar a operação aceita

Com uma sessão autorizada, envie `POST /api/v1/projects/{id}/deployments` com o
token CSRF e uma `Idempotency-Key` para a intenção de publicar. O corpo do
`202 Accepted` contém `id`, `status: "QUEUED"` e `statusUrl`. Faça um `GET`
no caminho retornado em `statusUrl` usando a mesma sessão. O `200` informa o
estado atual da operação. Continue consultando em `QUEUED`, `RUNNING` ou
`RECONCILING` e encerre ao receber `SUCCEEDED` ou `FAILED`.

O OpenAPI contém exemplos do envio e da consulta usando o mesmo ID. Nos casos
abaixo, o campo `requestId` do JSON coincide com o cabeçalho `X-Request-Id`.

| HTTP | Código | Cenário |
| --- | --- | --- |
| `403` | `FORBIDDEN` | A conta pertence à equipe e não tem permissão para publicar. |
| `404` | `NOT_FOUND` | A operação está inacessível à sessão, como em outra equipe. |
| `409` | `OPERATION_ACTIVE` | Outra intenção de publicar encontra uma operação em andamento para o mesmo projeto. |
| `412` | `STALE_REVISION` | A edição de configuração envia uma revisão antiga em `If-Match`. |

O [guia da raiz](../../README.md#6-preparar-a-vps-local-e-ativar-o-worker) explica como habilitar o worker.

### Autorização do GitHub

O endpoint `POST /github/start` aceita os propósitos `login`, `link`, `invitation` e `repositories`. O painel remove o código e o estado da URL de retorno e envia ambos a `POST /github/complete`. O servidor valida PKCE e o estado de uso único.

- **Login e vínculo.** O login usa o ID estável do GitHub de uma conta já vinculada e retorna um desafio de 2FA. O vínculo manual exige confirmação da senha do Teraploy.
- **Convite.** O aceite confirma o endereço do convite entre os e-mails verificados do GitHub. Para uma conta nova, vincula o ID e importa o nome do perfil quando disponível. Uma conta existente exige vínculo com o mesmo ID. A resposta sinaliza `githubInvitation` junto do desafio de 2FA.
- **Repositórios.** A autorização separada exige uma sessão autenticada e vínculo com o mesmo ID GitHub. Depois do consentimento, a API cifra a credencial delegada e retorna `step: "repositoriesConnected"`. O desvínculo exclui a credencial local e as solicitações em aberto. A revogação da OAuth App também pode ser feita no GitHub.

### Exemplo de resposta do deploy

O frontend envia `POST /projects/{project}/deployments` com `Idempotency-Key` e recebe HTTP 202. Consulte a URL retornada com a sessão atual. Um exemplo de resposta é

```json
{
  "id": "10101010-1111-4222-8333-123456789012",
  "status": "QUEUED",
  "statusUrl": "/api/v1/projects/20202020-1111-4222-8333-123456789012/operations/10101010-1111-4222-8333-123456789012"
}
```

| Etapa | Comportamento |
| --- | --- |
| DISPATCHING | O worker resolve o SHA e envia `deploy_id` e `expected_sha` à branch autorizada. O título do run precisa ser `Teraploy <deploy_id>`. |
| BUILDING | Acompanhamento do run por ID. Em caso de resposta perdida, aceita somente um candidato com evento, repositório, workflow, branch, título e SHA correspondentes. A tentativa deve ser 1. O prazo para o build é de 45 minutos. |
| PUBLISHING | Após sucesso, exige um artefato não expirado chamado `teraploy-<deploy_id>-<tentativa>-<digest hexadecimal>`. O executor confere a tag `run-<run_id>-<tentativa>`, o digest e o rótulo OCI de revisão. |
| HEALTHY | O executor exige HTTP 200 com `{"status":"ok","version":"<SHA>"}` no candidato e na porta final. O painel considera a operação publicada após `SUCCEEDED`. |
| RECONCILING | Após resultado remoto incerto, o worker consulta o diário. Se não houver confirmação, verifique o diário e os contêineres na VPS antes de intervir. |

A conta SSH do worker executa `/usr/local/bin/teraploy-executor`. O pedido é JSON no stdin e a resposta é JSON em stdout. Todo pedido informa os UUIDs `project` e `operation`.

| Ação | Pedido e resultado |
| --- | --- |
| `publish_checked` | Publicação e restauração enviam `image`, `tag`, `digest`, `sha`, `internal`, `external` e `health`. As variáveis chegam antes, por SFTP. O worker informa em `fallback` a identidade da versão anterior quando todas as revisões de variáveis usadas por ela continuam válidas. O executor verifica o candidato e a versão na porta final antes de registrar `published`. O recibo inclui `sha`, `digest`, `tag` e `container`. |
| `inspect` | Consulta o diário da mesma operação. Retorna o recibo gravado ou `{}` se o resultado ainda não foi registrado. |
| `delete` | Remove o contêiner do projeto. Registra `removed` quando o contêiner principal e o anterior estão ausentes. |
| `logs_checked` | Recebe o ID do contêiner ativo, `tail` igual a 100, 200 ou 500 e os nomes das variáveis da publicação. O executor valida a identidade pelo recibo e mascara os valores dessas variáveis e de chaves sensíveis reconhecidas. A saída é limitada a 16 KiB em UTF-8 e indica corte com `truncated: true`. A API exige `logs.read`. Um contêiner identificado e parado retorna `runtime: INACTIVE`. Falha de SSH ou ausência de confirmação retorna `503 EXECUTOR_UNAVAILABLE`. |

O executor serializa as chamadas por projeto e guarda os recibos por operação sob `~/.teraploy/<project>`. Uma repetição com o mesmo ID reapresenta o recibo quando disponível. O worker confere o ID e, para `published`, correlaciona SHA, digest, tag e ID do contêiner. Em caso de falha após a parada da versão anterior, o executor só a reinicia se identidade e digest corresponderem ao fallback autorizado, e confirma a saúde pelo SHA esperado. Quando a recuperação não pode manter uma versão saudável, o recibo `stopped` encerra a tentativa com `VPS_STOPPED`, limpa a versão ativa e preserva a reserva da porta. Timeout, resposta vazia ou recibo incompatível levam à reconciliação por `inspect`. Alterações de variáveis durante uma publicação ainda sem confirmação retornam `409 OPERATION_ACTIVE`.

Atualize o executor e a API juntos. O novo comando de publicação exige que ambos tenham o protocolo `publish_checked`.

Exemplo de consulta com os UUIDs da operação original, enviada à entrada padrão do executor

```json
{
  "action": "inspect",
  "project": "20202020-1111-4222-8333-123456789012",
  "operation": "10101010-1111-4222-8333-123456789012"
}
```

Após uma exclusão confirmada, o recibo dessa consulta é

```json
{
  "operation": "10101010-1111-4222-8333-123456789012",
  "status": "removed"
}
```

Sem recibo, o executor retorna `{}`. O painel continua acompanhando o `statusUrl` da operação até que a API tenha evidência para encerrar a reconciliação. Uma ação fora do protocolo é recusada antes de criar o diário ou chamar o Docker.

`publish_checked` e `delete` incluem a `generation` monotônica atribuída pelo PostgreSQL. Sob o lock do projeto, o executor guarda a maior geração e o ID da operação correspondente. Uma geração inferior ou já associada a outra operação retorna `STALE_GENERATION` antes de chamar o Docker. `inspect` continua consultando recibos históricos.

O worker envia um `.env` por SFTP na porta `2223`, com chave exclusiva e conta confinada em `/incoming`. O diretório é `0700` e a máscara do SFTP garante arquivo `0600` desde a criação. Após a escrita, o worker promove o arquivo para `<project>-<operation>.env` por rename. O executor de comando, na porta `2222`, usa o mesmo UID Unix para ler o staging sem conceder acesso por grupo. Ele valida nome, posse, modo e conteúdo e remove o arquivo após a leitura. A cópia temporária passada ao Docker também usa `0600`. Arquivos abandonados são removidos após 15 minutos, na próxima varredura.

Uma falha de upload encerra a tentativa como `SFTP_STAGING_FAILED` antes de chamar o executor. A confirmação da saúde da versão anterior após uma recuperação deve ser exercitada na TB-029.

A auditoria mantém os eventos por padrão. Para habilitar o expurgo automático, configure `AUDIT_RETENTION_DAYS` com pelo menos 30. A cada 15 minutos o serviço remove até 1.000 eventos elegíveis, preservando operações ativas ou pendentes.

## Verificação automatizada

```powershell
.\mvnw.cmd test
```

Os testes unitários verificam o vetor TOTP e a autenticação da cifra. Para executar também o teste HTTP com PostgreSQL, crie um banco de teste e informe a URL JDBC. O teste cria e remove um schema isolado com nome aleatório.

```powershell
docker compose exec postgres createdb -U teraploy teraploy_test
$env:TERAPLOY_TEST_JDBC_URL = 'jdbc:postgresql://127.0.0.1:55432/teraploy_test'
$env:TERAPLOY_TEST_DB_USER = 'teraploy'
$env:TERAPLOY_TEST_DB_PASSWORD = 'teraploy_local'
.\mvnw.cmd verify
```

O cenário de integração exercita login, MFA, CSRF, convite único, isolamento de equipe, autorização de projeto, cifragem de variável, disputa de idempotência, deploy, rollback, revogação de aprovação, exclusão e revogação de sessão. A suíte também exercita o adaptador de GitHub com respostas controladas para OAuth, catálogo, duas equipes com branches distintas, disparo, SHA divergente, duplicidade de candidatos e recuperação do run. Os testes não publicam no GHCR nem alteram a VPS.

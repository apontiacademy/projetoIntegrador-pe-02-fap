# Arquitetura do FullFast

[Voltar ao README](../README.md) · [API REST](API.md) · [Segurança](SECURITY.md) · [Validação](VALIDATION.md)

**Produto:** FullFast | **Equipe:** TeraFast | **Cliente:** Terabits

Escopo: MVP acadêmico local. Baseline funcional `6b8e3d7`; inventário de código coletado na revisão documental `67e0c47`, em 28/12/2026. A arquitetura abstrai operações de infraestrutura para o desenvolvedor, sem eliminar as necessidades de configuração da infraestrutura.

## 1. Visão de componentes

```mermaid
flowchart LR
    DEV["Desenvolvedor"] --> FE["React 19 / Vite 8"]
    FE -->|"REST + Bearer JWT"| API["Java 25 / Spring Boot 4"]
    API -->|"OAuth / repositórios / workflows"| GIT["GitHub"]
    API -->|"JPA / Flyway"| DB[("PostgreSQL 17")]
    GIT --> CI["GitHub Actions"]
    CI -->|"build + push"| REG["GHCR"]
    API -->|"SSHJ: SSH e SFTP"| EXEC["Execution Server - OpenSSH e Docker-in-Docker"]
    REG -->|"pull"| EXEC
    EXEC --> APP["Container da aplicação"]
    APP --> PORT["Porta alocada 4000-4020"]
```

| Camada | Tecnologia | Responsabilidade |
|---|---|---|
| Interface | React 19, Vite 8, Tailwind CSS 4, Axios | Login, dashboard, criação/importação de projetos, configurações, histórico, logs e onboarding. |
| API | Java 25, Spring Boot 4.0.10, Spring MVC, Maven | Contratos REST, regra de negócio, autorização e coordenação do ciclo de deploy. |
| Persistência | PostgreSQL 17, JPA, Flyway | Usuários, aplicações, variáveis criptografadas e registros de deployments. H2 é utilizado em testes. |
| Serviço auxiliar | Redis 7 | Provisionado no Compose. O inventário não comprova seu uso no ciclo de tokens, revogação ou filas. |
| Automação | GitHub Actions e GHCR | Executa o workflow do repositório cliente; publica a imagem utilizada no deploy. |
| Execução | Docker 29.8.0, OpenSSH, SSHJ 0.40.0, SFTP | Ambiente remoto simulado; recebe configurações e executa a imagem pelo Docker interno. |
| Métricas | Spring Boot Actuator e Micrometer/Prometheus | Endpoints de saúde e métricas; não equivale a uma pilha completa de monitoramento. |

A composição da raiz reúne frontend, API, PostgreSQL, Redis e servidor de execução. A API comunica-se com os serviços pela rede interna Docker. O Docker-in-Docker privilegia a reprodutibilidade desse laboratório, não constitui isolamento de produção entre clientes.

## 2. Organização da API

O código abaixo de `back-end/api/src/main/java/com/api` segue separação de responsabilidades.

| Pacote | Elementos relevantes |
|---|---|
| `controller` | 6 controllers: autenticação, aplicações, variáveis, repositórios GitHub, deploy/logs e saúde. |
| `service` | 13 serviços: regras de autenticação, criptografia, aplicações, repositórios, variáveis e orquestração. |
| `repository` | Persistência JPA das quatro entidades e integração de listagem de repositórios. |
| `entity` | User, Application, EnvVariable, Deployment e enums de estado. |
| `github` | `GitHubAuthClient`, `GitHubActionsClient`. |
| `integration/ssh` | `SshClient`, `SftpClient`, `DockerRemoteClient`. |
| `config` | Propriedades, segurança, filtro JWT, OpenAPI, executor assíncrono e validação do perfil de produção. |
| `dto`, `exception` | Contratos de entrada/saída e tratamento de erros. |

Modelo conceitual da persistência (sem inferir cardinalidades físicas adicionais):

```mermaid
erDiagram
    USER ||--o{ APPLICATION : owns
    APPLICATION ||--o{ ENV_VARIABLE : configures
    APPLICATION ||--o{ DEPLOYMENT : records
    USER ||--o{ DEPLOYMENT : triggers
```

O token do GitHub associado a User e os valores de EnvVariable são persistidos cifrados; Deployment guarda identificador, tag, status, timestamps e indicação de rollback.

## 3. Ciclo de deploy

```mermaid
sequenceDiagram
    actor U as Usuário
    participant F as Frontend
    participant A as API
    participant B as PostgreSQL
    participant G as GitHub Actions
    participant R as GHCR
    participant E as Execution Server
    U->>F: Solicita deploy
    F->>A: POST /api/applications/{applicationId}/deploy
    A->>B: Registra PENDING e aplicação QUEUED
    A->>G: Dispara workflow_dispatch autenticado
    A->>B: Registra RUNNING
    A-->>F: HTTP 202
    loop Monitoramento assíncrono
        A->>G: Localiza e consulta a execução
        G-->>A: Status e conclusão
    end
    G->>R: Publica imagem após testes/build
    alt Workflow concluído com sucesso
        A->>B: Aplicação DEPLOYING
        A->>E: SSH docker pull
        E->>R: Obtém tag do deployment
        A->>E: SFTP de arquivo de ambiente
        A->>E: Substitui container e verifica execução
        A->>B: SUCCEEDED / ONLINE se verificações OK
    else Falha ou timeout
        A->>B: FAILED
    end
    F->>A: Consulta histórico e status
    A-->>F: Resultado do deployment
```

| Serviço | Etapa |
|---|---|
| `DeploymentService` | Valida propriedade e concorrência, registra deployment PENDING com UUID próprio e tag `deploy-<UUID>`, aplicação QUEUED. |
| `DeploymentDispatchService` | Recupera o token cifrado do proprietário, decifra-o para comunicar com GitHub, dispara workflow e atualiza o registro para RUNNING ou FAILED. |
| `DeploymentAsyncService` | Agenda monitoramento ou execução do rollback no executor assíncrono. |
| `DeploymentPollingService` | Correlaciona execução do workflow, consulta status, marca BUILDING quando em progresso, aciona execução após sucesso, registra falhas/timeouts. |
| `DeploymentExecutionService` | Monta referência GHCR, decifra variáveis, faz pull, SFTP, substituição de container e verificação de execução. |
| `DeploymentRollbackService` | Localiza deployment anterior bem-sucedido da mesma aplicação, registra nova operação com a tag histórica. |
| `DeploymentLogsService` | Consulta logs do container por meio da integração remota. |

### Concorrência e monitoramento

- `DeploymentAsyncConfig`: pool inicial de 2 threads, máximo de 5, fila de 20; executor denominado `deploymentExecutor`. Não espera a finalização das tarefas no desligamento.
- Repositório consulta a aplicação para atualização e impede novo deploy/rollback se existir uma operação PENDING, RUNNING ou ROLLBACK.
- `DeploymentPollingService`: intervalo padrão de 5.000 ms, timeout de 600.000 ms e máximo de 120 tentativas, configuráveis. Repetição das consultas ao GitHub não significa repetição automática do dispatch.

### Estados

| Entidade | Valores definidos |
|---|---|
| ApplicationStatus | CREATED, QUEUED, BUILDING, DEPLOYING, ONLINE, RUNNING, STOPPED, FAILED |
| DeploymentStatus | PENDING, RUNNING, SUCCESS, SUCCEEDED, FAILED, ROLLBACK, CANCELLED |

```mermaid
stateDiagram-v2
    [*] --> QUEUED
    QUEUED --> BUILDING: workflow em progresso
    QUEUED --> DEPLOYING: build concluído
    BUILDING --> DEPLOYING: build concluído
    DEPLOYING --> ONLINE: container em execução
    QUEUED --> FAILED
    BUILDING --> FAILED
    DEPLOYING --> FAILED
```

O diagrama representa o fluxo principal observado, não todas as possibilidades dos enums. A execução remota bem-sucedida usa SUCCEEDED; a busca de versões para rollback aceita SUCCESS e SUCCEEDED. A validação do container usa três verificações de `State.Running`, separadas por 2 s; não é uma verificação HTTP de readiness.

## 4. Contrato do repositório cliente

Arquivo de referência: [infra/workflow-templates/deploy.yml](../infra/workflow-templates/deploy.yml).

| Requisito | Contrato |
|---|---|
| Repositório | GitHub acessível à conta autenticada, com branch/ref e workflow compatíveis. |
| Build | Dockerfile e contexto de build na raiz conforme template. |
| Workflow | `.github/workflows/deploy.yml` no repositório cliente (ou arquivo compatível configurado). |
| Gatilho | `workflow_dispatch`. |
| Inputs obrigatórios | `deployment_id` e `image_tag` (strings). |
| Identificação | `run-name: FullFast ${{ inputs.deployment_id }}` para correlação da execução. |
| Tag | Backend gera `deploy-<UUID>`. |
| Imagem | `ghcr.io/<owner>/<repo>:<image_tag>`, nome de owner/repo em minúsculas. |
| Permissões no workflow | `contents: read`, `packages: write`; publicação via `GITHUB_TOKEN`. |
| Testes | Template detecta Maven Wrapper, npm com lockfile ou Gradle Wrapper; outros stacks exigem adaptação explícita (por exemplo, Python). |
| Execução | Imagem Linux compatível com a arquitetura do servidor, porta interna descrita no projeto e variáveis necessárias. |

Permissões de OAuth, habilitação do workflow e acesso de leitura da imagem pelo servidor são pré-condições distintas. A publicação no GHCR não garante que uma imagem privada possa ser obtida pelo servidor. O laboratório validou imagem pública; a autenticação de pull privado deve ser validada separadamente.

## 5. Execução remota e rollback

`SshClient` usa SSHJ, autenticação por chave, arquivo known_hosts e timeouts. `SftpClient` grava um arquivo temporário e promove-o ao destino com permissões restritivas. `DockerRemoteClient` valida parâmetros, executa pull, stop, rm, run e consulta de status/logs.

A execução de aplicações usa rede Docker configurada, `--env-file`, mapeamento de portas e política `unless-stopped`. O Compose do laboratório publica o SSH do servidor na porta 2222 e reserva 21 portas de aplicação, 4000 a 4020. As portas do host devem ser limitadas ao escopo de acesso pretendido.

Rollback cria novo registro, reutiliza a tag da versão anterior bem-sucedida, aciona a execução remota sem novo build e registra seu resultado. O fluxo não versiona o conteúdo das variáveis de ambiente; utiliza as variáveis vigentes na execução. A tag identificada por UUID facilita rastreabilidade, mas não equivale a uma referência por digest imutável. Não há evidência de restauração automática em caso de falha após remoção do container anterior, nem de zero downtime.

## 6. Decisões e limites

- Java/Spring Boot: suporte a API REST, segurança, persistência relacional e integração SSHJ no mesmo backend; a escolha descreve adequação técnica, não superioridade demonstrada sobre outras linguagens.
- Docker Compose: ambiente integrado e reproduzível com um comando após configuração.
- GitHub Actions/GHCR: reutilização de uma esteira e registro existentes, mantendo um contrato para os repositórios clientes.
- PostgreSQL: persistência relacional do domínio; autenticação participa de fluxo OAuth/JWT, não de um cadastro local por senha.
- Escopo de demonstração: sem provisionamento multi-cloud, isolamento produtivo ou SLA medido. Ver [Segurança](SECURITY.md) e [Validação](VALIDATION.md).

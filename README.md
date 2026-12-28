# FullFast

### Do código à nuvem, com automação e segurança.

Plataforma self-service de deploy e automação de infraestrutura desenvolvida pela equipe **TeraFast**, como parte do Projeto Integrador do Programa FAP 2026.

![Status](https://img.shields.io/badge/Status-MVP%20Local-10B981)
![Java](https://img.shields.io/badge/Java-25-ED8B00)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.0.10-6DB33F)
![React](https://img.shields.io/badge/React-19-61DAFB)
![Docker](https://img.shields.io/badge/Docker-29.8.0-2496ED)
![CI/CD](https://img.shields.io/badge/CI%2FCD-GitHub%20Actions-2088FF)

---

## Documentação técnica

| Documento | Conteúdo |
|---|---|
| [Arquitetura](docs/ARCHITECTURE.md) | Componentes, estados, contrato de deploy, execução remota e rollback |
| [API REST](docs/API.md) | Inventário de 19 rotas, autenticação, permissões e fluxo de integração |
| [Segurança e DevSecOps](docs/SECURITY.md) | Controles implementados, evidências, limites do laboratório e hardening |
| [Validação e indicadores](docs/VALIDATION.md) | Resultados aferidos, baselines, metodologia e próximos testes |

Baseline funcional documentada: `6b8e3d7` (main/develop no inventário de 28/12/2026). A documentação foi aprofundada a partir do inventário técnico da revisão `67e0c47`. Os resultados de testes possuem baselines próprios.

## 1. Sobre o projeto

O FullFast é uma plataforma de automação de deploy inspirada em soluções de mercado como Vercel e Render.

Seu objetivo é simplificar a publicação de aplicações containerizadas, centralizando operações de integração, configuração, execução e acompanhamento em uma interface web.

O produto foi desenvolvido no contexto acadêmico do Programa FAP, com foco na aplicação prática da cultura DevOps, integração contínua, entrega contínua, infraestrutura e segurança.

- **Produto:** FullFast
- **Equipe:** TeraFast
- **Programa:** FAP 2026 - Aponti Academy
- **Trilha:** DevOps
- **Turma:** 02
- **Grupo:** 05
- **Cliente:** Terabits
- **Referências de mercado:** Vercel e Render

## 2. Problema

A publicação de aplicações pode exigir diversas operações manuais, como:

- Configuração de ambientes de execução.
- Acesso remoto a servidores.
- Gerenciamento de variáveis de ambiente.
- Construção e distribuição de imagens Docker.
- Inicialização e atualização de containers.
- Consulta de logs e recuperação de versões.
- Integração entre diferentes ferramentas.

A fragmentação dessas atividades aumenta a complexidade operacional e a possibilidade de erros.

## 3. Solução

O FullFast centraliza etapas do processo de deploy em uma plataforma self-service integrada ao GitHub.

| Processo | Abordagem convencional | FullFast |
|---|---|---|
| Acesso remoto | Operações manuais por SSH | Orquestração automatizada |
| Configuração | Edição manual de arquivos | Gerenciamento pela plataforma |
| Build | Comandos executados manualmente | GitHub Actions |
| Distribuição | Publicação manual de imagens | GitHub Container Registry |
| Deploy | Execução manual de containers | Automação via SSH e Docker |
| Logs | Consulta pelo terminal | API e interface web |
| Rollback | Reaplicação manual de versões | Orquestração pela plataforma |
| Infraestrutura | Servidor dedicado | Ambiente local simulado no MVP |

## 4. Funcionalidades

- Autenticação por GitHub OAuth 2.0 e JWT.
- Integração com repositórios GitHub autorizados.
- Gestão de aplicações.
- Alocação automática de portas.
- Gerenciamento de variáveis de ambiente.
- Criptografia AES-256-GCM.
- Disparo de workflows GitHub Actions.
- Acompanhamento do processo de deploy.
- Distribuição de imagens pelo GHCR.
- Execução remota via SSH e SFTP.
- Histórico de deployments.
- Consulta de logs.
- Rollback de aplicações.
- Documentação Swagger/OpenAPI.
- Product Tour para orientação inicial.

A disponibilidade e o comportamento de cada funcionalidade dependem da configuração do ambiente e da compatibilidade do repositório utilizado.

## 5. Arquitetura

```mermaid
flowchart LR
    DEV["Desenvolvedor"] --> FE["React / Vite"]
    FE -->|"REST / JWT"| BE["Java 25 / Spring Boot"]
    BE -->|"OAuth e repositorios"| GH["GitHub"]
    BE -->|"JPA / Flyway"| DB[("PostgreSQL")]
    REDIS[("Redis (serviço provisionado)")]
    BE -->|"workflow_dispatch / polling"| GHA["GitHub Actions"]
    GHA -->|"Build e push"| GHCR["GHCR"]
    BE -->|"SSHJ / SSH / SFTP"| EXEC["Execution Server"]
    GHCR -->|"Docker pull"| EXEC
    EXEC --> APP["Aplicacoes :4000-4020"]
```

### Componentes

| Componente | Responsabilidade |
|---|---|
| Frontend | Interface, autenticação e gestão de projetos |
| Backend | API REST, persistência e orquestração |
| PostgreSQL | Persistência dos dados |
| Redis | Serviço provisionado no Compose; uso funcional não validado |
| GitHub | Autenticação e acesso aos repositórios |
| GitHub Actions | Automação de build e publicação |
| GHCR | Armazenamento das imagens Docker |
| Execution Server | Execução e gerenciamento dos containers |
| SSHJ | Comunicação SSH/SFTP a partir do backend Java |
| OpenSSH | Serviço SSH no ambiente de execução |

O Execution Server utiliza Docker-in-Docker para simular um servidor remoto em ambiente local.

## 6. Stack tecnológica

| Área | Tecnologias |
|---|---|
| Backend | Java 25, Spring Boot 4.0.10, Maven |
| API | REST, Spring MVC, Swagger/OpenAPI |
| Segurança | Spring Security, JWT, OAuth 2.0, AES-256-GCM |
| Comunicação remota | SSHJ 0.40.0, OpenSSH, SFTP |
| Frontend | React 19, Vite 8, Tailwind CSS 4, Axios |
| Persistência | PostgreSQL 17, Spring Data JPA, Flyway |
| Testes | H2, Maven e Spring Boot Test |
| Serviço auxiliar | Redis 7 |
| Infraestrutura | Docker 29.8.0, Docker Compose, Alpine Linux |
| CI/CD | GitHub Actions e GHCR |
| Métricas | Spring Boot Actuator e Micrometer/Prometheus |
| Versionamento | Git e GitHub |

## 7. Estrutura do repositório

```text
FullFast/
├── .github/
│   └── workflows/
│       ├── backend-ci.yml
│       └── frontend-ci.yml
├── back-end/
│   └── api/
├── front-end/
├── infra/
│   ├── execution-server/
│   └── workflow-templates/
│       └── deploy.yml
├── docs/
│   ├── ARCHITECTURE.md
│   ├── API.md
│   ├── SECURITY.md
│   └── VALIDATION.md
├── compose.yaml
└── README.md
```

## 8. Fluxo de deploy

1. O desenvolvedor autentica-se com o GitHub.
2. Seleciona ou importa um repositório compatível.
3. Configura a aplicação e suas variáveis de ambiente.
4. Solicita o deploy pelo painel.
5. O backend dispara o workflow GitHub Actions.
6. O workflow constrói e publica a imagem no GHCR.
7. O backend acompanha o status da execução.
8. As configurações são transferidas via SFTP.
9. O Execution Server executa a imagem Docker.
10. O backend valida se o container permanece em execução e registra o resultado. A disponibilidade HTTP deve ser aferida separadamente.

```mermaid
sequenceDiagram
    actor Dev as Desenvolvedor
    participant FE as Frontend
    participant API as Backend
    participant CI as GitHub Actions
    participant REG as GHCR
    participant EX as Execution Server

    Dev->>FE: Solicita deploy
    FE->>API: Envia solicitacao
    API->>CI: workflow_dispatch
    CI->>CI: Build e etapas configuradas
    CI->>REG: Publica imagem
    API->>CI: Consulta status
    CI-->>API: Resultado
    API->>EX: SFTP e comandos SSH
    EX->>REG: Docker pull
    EX->>EX: Executa container
    API-->>FE: Status do deploy
    FE-->>Dev: Resultado e acesso
```

## 9. Execução local

### Pré-requisitos

- Git.
- Docker Desktop ou Docker Engine.
- Docker Compose.
- Cliente OpenSSH.
- GitHub OAuth App para autenticação real.
- Java 25 para execução do backend fora do Docker.
- Node.js 24.14.0 como referência utilizada na CI do frontend.

### Clonar o repositório

```bash
git clone https://github.com/vlacerda93/FullFast.git
cd FullFast
```

### Configuração no Windows PowerShell

Execute a partir da raiz do projeto:

```powershell
if (!(Test-Path back-end/api/.env)) {
    Copy-Item back-end/api/.env.example back-end/api/.env
}

if (!(Test-Path front-end/.env)) {
    Copy-Item front-end/.env.example front-end/.env
}

New-Item -ItemType Directory -Force infra/execution-server/keys

if (!(Test-Path infra/execution-server/keys/id_ed25519)) {
    & $env:ComSpec /c 'ssh-keygen -t ed25519 -N "" -C fullfast-devops-local -f infra/execution-server/keys/id_ed25519'
}

if (!(Test-Path infra/execution-server/keys/authorized_keys)) {
    Copy-Item infra/execution-server/keys/id_ed25519.pub infra/execution-server/keys/authorized_keys
}
```

### Configuração no Linux/macOS

```bash
test -f back-end/api/.env || cp back-end/api/.env.example back-end/api/.env
test -f front-end/.env || cp front-end/.env.example front-end/.env

mkdir -p infra/execution-server/keys

if [ ! -f infra/execution-server/keys/id_ed25519 ]; then
  ssh-keygen -t ed25519 -N "" -C fullfast-devops-local -f infra/execution-server/keys/id_ed25519
fi

if [ ! -f infra/execution-server/keys/authorized_keys ]; then
  cp infra/execution-server/keys/id_ed25519.pub infra/execution-server/keys/authorized_keys
fi
```

A chave sem passphrase é destinada exclusivamente ao laboratório local.

### Variáveis de ambiente

Configure os arquivos `.env` conforme os exemplos do repositório.

- Utilize valores aleatórios e distintos para `MASTER_ENCRYPTION_KEY` e `JWT_SECRET`.
- Gere 32 bytes aleatórios codificados em Base64 para cada segredo, conforme a configuração da aplicação.
- Configure as credenciais do GitHub OAuth App.
- Configure o callback `http://localhost:5173/auth/callback`.
- Nunca publique valores reais de credenciais ou chaves privadas.

Exemplo de geração de segredo com OpenSSL:

```bash
openssl rand -base64 32
```

### Inicializar a plataforma

Após configurar os arquivos de ambiente e as chaves:

```bash
docker compose up --build -d
docker compose ps
```

Para acompanhar os logs:

```bash
docker compose logs -f
```

### Endereços locais

| Serviço | Endereço |
|---|---|
| Frontend | http://localhost:5173 |
| Backend | http://localhost:8080 |
| Swagger | http://localhost:8080/swagger-ui.html |
| SSH do Execution Server | 127.0.0.1:2222 |
| Aplicações publicadas | localhost:4000-4020 |

### Encerrar o ambiente

```bash
docker compose down
```

Não utilize a opção `-v` caso deseje preservar os volumes e os dados.

### Frontend sem Docker

No PowerShell:

```powershell
cd front-end
npm ci

$env:VITE_USE_MOCK = "false"
$env:VITE_API_URL = "/api"
$env:VITE_GITHUB_CLIENT_ID = "SEU_CLIENT_ID"

npm run dev
```

Para utilizar o modo simulado:

```powershell
$env:VITE_USE_MOCK = "true"
npm run dev
```

## 10. Preparação de aplicações para deploy

O repositório da aplicação deve possuir:

1. Um Dockerfile compatível.
2. Um workflow de deploy baseado no [template do FullFast](infra/workflow-templates/deploy.yml).
3. Permissões GitHub adequadas.
4. Configuração compatível de portas e variáveis de ambiente.

O workflow deve respeitar os parâmetros `deployment_id` e `image_tag`, o nome de execução `FullFast <deployment_id>` e a publicação em `ghcr.io/<owner>/<repo>:<image_tag>`. Consulte o [contrato de integração](docs/ARCHITECTURE.md#contrato-do-repositório-cliente).

## 11. Integração contínua e testes

| Workflow | Responsabilidade |
|---|---|
| Backend CI | Compilação, testes e geração do JAR |
| Docker Build | Construção e validação da imagem backend |
| Frontend CI | Instalação, auditoria, lint e build |
| Deploy Template | Automação da publicação de aplicações compatíveis |

O workflow backend verifica a configuração do usuário não root, o runtime Java, o artefato da aplicação e a existência do healthcheck.

### Testes backend

Linux/macOS:

```bash
cd back-end/api
./mvnw -B -ntp clean verify
```

### Testes de integração SSH/SFTP/Docker

Com o Execution Server configurado:

```bash
RUN_SSH_INTEGRATION_TESTS=true ./mvnw test -Dtest="com.api.integration.ssh.*Test"
```

### Validação frontend

```bash
cd front-end
npm ci
npm run lint
npm run build
```

## 12. Indicadores e evidências

Os resultados abaixo foram reportados durante as validações do projeto em ambiente de desenvolvimento.

| Indicador | Resultado |
|---|---|
| Testes backend reportados no README anterior | 142 |
| Testes de integração SSH/SFTP/Docker reportados | 34 |
| Deploy ponta a ponta reportado | Aproximadamente 55 segundos |
| Deploy de versão 1 reportado | 57,13 segundos |
| Deploy de versão 2 reportado | 61,34 segundos |
| Rollback reportado | 19,34 segundos |

### Validações complementares

| Indicador | Resultado |
|---|---|
| Testes unitários de criptografia | 14/14 aprovados |
| Testes da aplicação de demonstração | 7/7 aprovados |
| Pipeline da aplicação de demonstração | 37 segundos |
| Permissão do arquivo remoto de ambiente | 600 |
| Permissão do diretório da aplicação | 700 |

Os testes complementares foram realizados em baselines e ambientes específicos durante o desenvolvimento.

Os tempos de execução são medições pontuais, não representam SLA e podem variar conforme hardware, rede, cache e características da aplicação.

O tempo de pipeline não equivale ao tempo total de deploy. As contagens de testes não devem ser somadas, pois podem existir sobreposições entre as suítes.

## 13. Segurança e DevSecOps

O projeto incorpora controles de segurança em diferentes componentes do ciclo de publicação.

| Controle | Implementação ou validação |
|---|---|
| Autenticação | GitHub OAuth e JWT |
| Proteção de variáveis | AES-256-GCM |
| Comunicação remota | SSH e SFTP |
| Autenticação SSH | Chaves ED25519 |
| Identidade do servidor | Verificação de host via `known_hosts` e persistência da chave do servidor |
| Permissões | Arquivos 600 e diretórios 700 |
| Backend Docker | Validação de usuário não root na CI |
| Dependências frontend | npm audit informativo |
| Credenciais | Exclusão de arquivos sensíveis do versionamento |
| Auditoria complementar | Verificações com Gitleaks e testes criptográficos |

Esses controles não representam certificação de segurança nem garantia de ausência de vulnerabilidades.

### Boas práticas

- Nunca versionar arquivos `.env` ou chaves SSH privadas.
- Utilizar credenciais distintas por ambiente.
- Aplicar o princípio do menor privilégio.
- Revisar alterações por Pull Request.
- Evitar a exposição de segredos em logs e evidências.
- Validar a identidade do servidor SSH.
- Revisar dependências e imagens Docker.

## 14. Limitações do MVP

O ambiente atual é destinado a desenvolvimento, demonstração e validação acadêmica.

- O Execution Server utiliza Docker-in-Docker em modo privilegiado.
- O acesso ao grupo Docker concede privilégios elevados.
- Não existe garantia de isolamento multi-tenant para produção.
- PostgreSQL utiliza autenticação trust no Compose local.
- Redis está configurado sem senha no ambiente local.
- As portas da API e do frontend não estão explicitamente vinculadas ao loopback no Compose raiz.
- A auditoria npm do frontend não bloqueia o pipeline em caso de falha.
- A integridade dos valores das variáveis de ambiente até o runtime requer validação complementar; houve divergência observada na demonstração.
- O provisionamento em provedores externos não faz parte do MVP atual.

A implantação em produção exige revisão de autenticação, autorização, isolamento, rede, credenciais, HTTPS, observabilidade e políticas de segurança.

## 15. Roadmap de evolução

As funcionalidades abaixo representam propostas futuras, não entregas concluídas.

### DevOps

- Integração com infraestrutura externa.
- Provisionamento automatizado com Infrastructure as Code.
- Evolução da observabilidade.
- Estratégias de recuperação e escalabilidade.

### DevSecOps

- Controle de acesso baseado em papéis (RBAC).
- Revisão das permissões de usuários.
- Secret Scanning integrado ao pipeline.
- Análise de dependências e imagens Docker.
- Security Gates automatizados.
- FullFast Security Center.
- Hardening da infraestrutura.

### FinOps e Cloud

- FullFast Cloud Advisor.
- Comparação de serviços e estimativas de custos.
- Avaliação de AWS, Azure, Google Cloud e Oracle Cloud.
- Seleção de infraestrutura conforme requisitos técnicos.
- Evolução para provisionamento multi-cloud.

### Experiência do usuário

- Cadastro e autenticação por e-mail.
- Vinculação de contas GitHub.
- Aprimoramento da importação de repositórios.
- Evolução do onboarding.

## 16. Equipe TeraFast

| Integrante | Área de contribuição |
|---|---|
| Alan Cezar | Frontend e integração de repositórios |
| Alexsandra Tavares | DevOps, infraestrutura, CI/CD e DevSecOps |
| Carlos Eduardo | Frontend, prototipação e experiência do usuário |
| Edson Vinícius | Backend |
| Ronaldo Malta | Backend, persistência e orquestração |
| Vinícius Lacerda | Integração, governança, CI/CD e documentação |

O projeto foi desenvolvido de forma colaborativa, com responsabilidades compartilhadas entre frontend, backend e DevOps.

## 17. Cultura DevOps

O desenvolvimento do FullFast proporcionou uma experiência prática de integração entre pessoas, processos e tecnologias.

Entre os aprendizados estão:

- Colaboração entre diferentes áreas técnicas.
- Versionamento e revisão de código.
- Integração contínua e entrega contínua.
- Automação de infraestrutura.
- Resolução de problemas de integração.
- Segurança ao longo do ciclo de desenvolvimento.
- Comunicação, negociação e responsabilidade compartilhada.
- Documentação e melhoria contínua.

## 18. Contexto acadêmico

Projeto Integrador desenvolvido durante a formação DevOps do Programa FAP 2026, Aponti Academy.

**Turma 02 | Grupo 05**

**Professor:** Bruno Állexys

**Equipe:** TeraFast

**Produto:** FullFast

---

**FullFast | Deploy. Secure. Scale.**

Do código à nuvem, com automação e segurança.

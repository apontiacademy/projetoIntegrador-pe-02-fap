# Terabits Deploy Platform — Backend

API REST desenvolvida em **Java 21** e **Spring Boot 3.4** para orquestração de deploys automatizados via **GitHub Actions** e publicação em servidores Linux via **SSH/SFTP** (`JSch`), com cofre de variáveis de ambiente cifradas em **AES-256-GCM** e persistência em **PostgreSQL 16** com **Flyway**.

---

## Stack & Arquitetura

* **Linguagem & Framework:** Java 21, Spring Boot 3.4.3 (Web, Security, Data JPA, Validation)
* **Base de Dados & Migrations:** PostgreSQL 16 + Flyway (`V1__init_schema.sql`)
* **Autenticação & Segurança:** JWT (`HS512`), BCrypt, AES-256-GCM (cofre de `.env`), HMAC SHA-256 (webhooks GitHub) e sanitização contra *Command Injection*
* **Infraestrutura & Deploy:** Integração SSH/SFTP com chaves `Ed25519` para provisionamento de containers Docker na VPS (`external_port` alocada automaticamente entre `4000` e `4020`)

---

## Como Executar Localmente

### 1. Subir a Infraestrutura Docker (PostgreSQL + VPS Simulada)
Na raiz do repositório:

    ssh-keygen -t ed25519 -f infra/keys/id_ed25519 -N ""
    docker compose up -d

### 2. Iniciar a API Spring Boot

    cd backend
    DB_PORT=5434 ./mvnw spring-boot:run


A API ficará disponível em `http://localhost:8080`.

---

## Principais Endpoints

| Método | Rota | Autenticação | Descrição |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/auth/register` | Pública | Registra um novo usuário e devolve o token JWT |
| `POST` | `/api/auth/login` | Pública | Autentica o usuário e devolve o token JWT |
| `GET` | `/api/auth/me` | Bearer JWT | Retorna os dados do usuário autenticado |
| `POST` | `/api/applications` | Bearer JWT | Cria uma aplicação e aloca uma porta externa (`4000–4020`) |
| `GET` | `/api/applications` | Bearer JWT | Lista as aplicações do usuário |
| `PUT` | `/api/applications/{id}/env` | Bearer JWT | Salva/atualiza uma variável de ambiente cifrada (AES-256-GCM) |
| `GET` | `/api/applications/{id}/env` | Bearer JWT | Lista as chaves das variáveis configuradas (sem expor valores) |
| `PUT`, `DELETE` | `/api/applications/{id}` | Bearer JWT | Edita ou exclui um projeto do próprio usuário |
| `GET` | `/api/github/repositories` | Bearer JWT | Lista os repositórios em que o usuário pode fazer deploy |
| `POST` | `/api/applications/{id}/deployments` | Bearer JWT | Dispara um novo deploy via GitHub Actions (`workflow_dispatch`) |
| `GET` | `/api/applications/{id}/deployments` | Bearer JWT | Lista o histórico de deploys da aplicação |
| `POST` | `/api/applications/{id}/deployments/{deployId}/rollback` | Bearer JWT | Reverte a aplicação para a imagem Docker de um deploy anterior |
| `GET` | `/api/applications/{id}/logs` | Bearer JWT | Obtém os logs em tempo real do container na VPS via SSH |
| `POST` | `/api/webhooks/github` | HMAC SHA-256 | Recebe eventos `workflow_run` do GitHub Actions e executa o deploy |

---

## Suíte de Testes Automatizados

Para executar todos os testes unitários e de integração (requer PostgreSQL ativo):

    cd backend
    DB_PORT=5434 sh mvnw test

### Cobertura dos Testes (`20 testes executados`)

| Classe de Teste | Tipo | Cenários Validados |
| :--- | :--- | :--- |
| `TerabitsApiIntegrationTest` | Integração (`@SpringBootTest` + `MockMvc`) | Bloqueio de rotas sem JWT (`403`), registro/login, criação de app com alocação de porta `4000–4020`, cifragem AES-256-GCM no banco sem exposição no `GET /env`, validação HMAC no webhook e registro de estado de deploy |
| `DeploymentServiceTest` | Unitário | Status dos deploys, eventos de execuções antigas ou encerradas e cancelamento de execuções no GitHub |
| `CryptoServiceTest` | Unitário | Cifragem e decifragem AES-256-GCM, geração de IV único por operação e rejeição de `authTag` adulterada |
| `InputSanitizerTest` | Unitário | Validação de *slugs*, chaves de variáveis de ambiente, referências Git e tags Docker contra tentativas de *Command Injection* |
| `GitHubActionsServiceTest` | Unitário | Verificação de assinatura `X-Hub-Signature-256` (HMAC SHA-256) e rejeição de payloads adulterados |
| `BackendTerabitsApplicationTests` | Contexto Spring | Carregamento completo do contexto da aplicação, JPA e validação das migrations Flyway |
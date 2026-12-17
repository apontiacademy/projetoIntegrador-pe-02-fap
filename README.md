# Terabits Deploy Platform

Plataforma self-service para publicar aplicações em um servidor Linux com Docker, no estilo Render, Vercel ou Railway. O desenvolvedor cadastra o repositório, configura as variáveis de ambiente e acompanha os deploys pelo navegador, sem acessar o servidor por SSH.

Projeto Integrador FAP / Aponti 2026. **Em desenvolvimento:** veja [Estado atual](#estado-atual).

---

## Arquitetura

1. **Painel web (React + Vite):** cadastro de projetos, variáveis de ambiente, histórico de deploys, logs e rollback.
2. **API (Java + Spring Boot):** autenticação, alocação de portas, cifragem das variáveis, disparo do workflow no GitHub e execução de comandos na VPS por SSH/SFTP.
3. **GitHub Actions:** o workflow do repositório da aplicação gera a imagem Docker, publica no GitHub Container Registry (`ghcr.io`) e avisa a API por webhook.
4. **VPS (Linux + Docker):** recebe o arquivo `.env` (`chmod 600`), baixa a imagem e substitui o contêiner em execução. No ambiente local ela é simulada em um contêiner.

| Camada | Tecnologias |
| :--- | :--- |
| Frontend | React, TypeScript, Vite, Tailwind CSS, React Router |
| Backend | Java 21, Spring Boot, Spring Security (JWT), Spring Data JPA, JSch |
| Banco de dados | PostgreSQL 16 com Flyway |
| Infraestrutura | Docker, Docker Compose, OpenSSH |

### Branches

| Branch | Conteúdo |
| :--- | :--- |
| `main` | Versão estável |
| `develop` | Integração: as novidades chegam aqui primeiro |

O painel completo, o login com GitHub, a lista de repositórios e o workflow de publicação estão na `develop` e passam para a `main` quando o Pull Request entre as duas é aprovado. Este README descreve a `develop`.

### Estrutura do repositório

```
backend/    API Spring Boot
frontend/   Painel web
infra/      VPS simulada, chaves SSH locais e scripts
.github/    Workflow do GitHub Actions
```

---

## Como rodar localmente

### Pré-requisitos

- Docker com Docker Compose (no Windows e no macOS, o Docker Desktop aberto)
- Java (JDK) 21
- Node.js 20.19 ou superior, ou 22.12 ou superior
- Git e cliente OpenSSH

### 1. Gerar a chave SSH (só na primeira vez)

Na raiz do projeto, caso `infra/keys/id_ed25519` ainda não exista:

```bash
ssh-keygen -t ed25519 -f infra/keys/id_ed25519 -N "" -C "terabits-platform-api"
chmod 600 infra/keys/id_ed25519
```

No Windows PowerShell, use `-N '""'` no primeiro comando e ignore o `chmod`.

> Nunca compartilhe nem faça commit da chave privada.

### 2. Subir o banco e a VPS simulada

```bash
docker compose up -d --build
docker compose ps
```

### 3. Subir o backend

```bash
cd backend
DB_PORT=5434 sh mvnw spring-boot:run
```

No Windows PowerShell:

```powershell
cd backend
$env:DB_PORT=5434
./mvnw spring-boot:run
```

O PostgreSQL do Docker fica na porta **5434**, por isso o `DB_PORT`.

### 4. Subir o frontend

Em outro terminal, a partir da raiz:

```bash
cd frontend
npm install
npm run dev
```

| Serviço | Endereço |
| :--- | :--- |
| Painel web | <http://localhost:5173> |
| API | <http://localhost:8080> |
| Swagger | <http://localhost:8080/swagger-ui.html> |

Não há usuário pronto no banco: na tela de login, use **Criar conta**.

### Parar

`Ctrl + C` nos terminais do backend e do frontend, depois `docker compose down` na raiz. Os dados são preservados; a opção `-v` apaga o banco.

---

## Variáveis de ambiente

Há valores padrão para o ambiente local. **Fora dele, defina todos os segredos.** O backend não lê um arquivo `.env` sozinho: exporte as variáveis no terminal ou configure na sua IDE.

| Variável | Padrão | Para quê |
| :--- | :--- | :--- |
| `DB_HOST`, `DB_PORT`, `DB_NAME` | `localhost`, `5432`, `terabits_platform` | Endereço do banco (use `DB_PORT=5434` com o Docker) |
| `DB_USER`, `DB_PASSWORD` | usuário e senha do `docker-compose.yml` | Credenciais do banco |
| `JWT_SECRET` | valor de desenvolvimento | Assinatura dos tokens de login |
| `AES_MASTER_KEY` | valor de desenvolvimento | Chave de 64 caracteres hexadecimais que cifra as variáveis das aplicações |
| `GITHUB_TOKEN` | vazio | Disparo dos workflows; sem ele, nada é disparado |
| `GITHUB_CLIENT_ID`, `GITHUB_CLIENT_SECRET` | app OAuth de desenvolvimento | Login com GitHub |
| `GITHUB_WEBHOOK_SECRET` | valor de desenvolvimento | Validação da assinatura do webhook |
| `VPS_HOST`, `VPS_SSH_PORT`, `VPS_USER` | `localhost`, `2222`, `deploy-terabits` | Acesso SSH à VPS |
| `VPS_KEY_PATH` | `./infra/keys/id_ed25519` | Chave privada SSH |
| `VITE_API_URL` | `http://localhost:8080/api` | Endereço da API usado pelo frontend (`frontend/.env`) |

---

## Estado atual

**Disponível**

- Cadastro e login com e-mail e senha, ou com o GitHub
- Cadastro e listagem de projetos, escolhendo o repositório em uma lista (só os que você tem permissão de escrita)
- Porta externa alocada automaticamente entre 4000 e 4020
- Variáveis de ambiente cifradas com AES-256-GCM (a API não devolve os valores)
- Workflow com análise de segredos, build da imagem, varredura de vulnerabilidades e publicação no GHCR
- Deploy, histórico, rollback para uma imagem anterior e logs do contêiner

**Pendente**

- O disparo do workflow usa o `GITHUB_TOKEN` do backend, e não o login de quem está usando o painel
- O workflow e o webhook precisam ser adicionados manualmente ao repositório de cada aplicação
- Permissão por dono do projeto: hoje qualquer usuário logado acessa todos os projetos
- Editar e excluir projetos
- Verificação de saúde (`/health`) depois do deploy

---

## Como fazer um deploy

1. No repositório da aplicação, adicione um `Dockerfile` (na raiz ou em `frontend/`) e copie o [workflow](.github/workflows/deployment.yml) para `.github/workflows/deployment.yml`, na branch padrão.
2. Exporte `GITHUB_TOKEN` (com os escopos `repo` e `workflow`) e um `GITHUB_WEBHOOK_SECRET` próprio antes de subir o backend.
3. Exponha `/api/webhooks/github` em uma URL pública, por exemplo com um túnel. Publique apenas esse caminho, não a API inteira.
4. No repositório da aplicação, crie um webhook para o evento `workflow_run`, em formato JSON, com essa URL e o mesmo segredo.
5. No painel, cadastre o projeto com o arquivo de workflow `deployment.yml` e a porta em que a aplicação escuta.

A VPS baixa a imagem sem autenticação, então o pacote no GHCR precisa ser público. Sem o token e o webhook, o deploy fica em **Em fila**.

---

> **Atenção:** a VPS simulada usa o Docker da sua máquina, o que dá a ela privilégios elevados. Use apenas em desenvolvimento.

---

## Mais informações

- [Backend: endpoints e testes](backend/README.md)
- [Frontend: passo a passo detalhado e problemas comuns](frontend/README.md)
- [VPS simulada: acesso e logs](infra/vps-simulada/README.md)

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

### 5. Abrir o túnel (necessário para o deploy concluir)

O GitHub avisa a API do fim do build por webhook, então a API precisa de uma URL pública. Instale o [cloudflared](https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/downloads/) e, em outro terminal, na raiz do projeto e com o backend rodando:

```bash
python3 infra/scripts/tunnel.py
```

No Windows, use `python`. Deixe o terminal aberto e espere a mensagem "Túnel pronto" (cerca de 2 minutos). Sem o túnel, o deploy fica parado em "Em fila". Se ele cair, reinicie o script e dispare um novo deploy.

| Serviço | Endereço |
| :--- | :--- |
| Painel web | <http://localhost:5173> |
| API | <http://localhost:8080> |
| Swagger | <http://localhost:8080/swagger-ui.html> |

Não há usuário pronto no banco: na tela de login, use **Criar conta**. O cadastro por e-mail e senha não depende de nenhum segredo, então quem for testar a plataforma consegue entrar sem o login com GitHub.

### Parar

`Ctrl + C` nos terminais do backend, do frontend e do túnel, depois `docker compose down` na raiz. Os dados são preservados; a opção `-v` apaga o banco.

---

## Variáveis de ambiente

Na primeira execução, o backend gera `JWT_SECRET`, `AES_MASTER_KEY` e `GITHUB_WEBHOOK_SECRET` em `backend/.secrets.properties`, que fica fora do Git. Variáveis de ambiente têm prioridade sobre o arquivo.

Para o login com GitHub, peça o *client secret* a quem administra o app OAuth e acrescente nesse arquivo (crie-o se não existir): `GITHUB_CLIENT_SECRET=...`. Nunca faça commit dele.

| Variável | Padrão | Para quê |
| :--- | :--- | :--- |
| `DB_HOST`, `DB_PORT`, `DB_NAME` | `localhost`, `5432`, `terabits_platform` | Endereço do banco (use `DB_PORT=5434` com o Docker) |
| `DB_USER`, `DB_PASSWORD` | usuário e senha do `docker-compose.yml` | Credenciais do banco |
| `JWT_SECRET` | gerado | Assinatura dos tokens de login |
| `AES_MASTER_KEY` | gerado | Chave de 64 caracteres hexadecimais que cifra variáveis e tokens |
| `GITHUB_CLIENT_ID`, `GITHUB_CLIENT_SECRET` | ID do app de desenvolvimento; sem segredo | Login com GitHub |
| `GITHUB_WEBHOOK_SECRET` | gerado | Validação da assinatura do webhook |
| `FRONTEND_URL` | `http://localhost:5173` | Endereço do frontend (redirecionamento pós-login e CORS) |
| `GITHUB_REDIRECT_URI` | `http://localhost:8080/login/oauth2/code/github` | Callback do login GitHub; em produção use `https://<api>/login/oauth2/code/github` e cadastre o mesmo valor no app OAuth |
| `PUBLIC_URL` | URL gravada pelo túnel | Endereço público usado no webhook |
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
- Cada usuário vê e controla apenas os próprios projetos
- Edição e exclusão de projetos (a exclusão funciona mesmo com um deploy em andamento e cancela a execução no GitHub)
- Verificação de saúde após o deploy
- Deploys sem retorno do GitHub há mais de 30 minutos são encerrados com erro
- Criação automática do workflow e do webhook no repositório
- Workflow com análise de segredos, build da imagem, varredura de vulnerabilidades e publicação no GHCR
- Deploy, histórico, rollback para uma imagem anterior e logs do contêiner

**Pendente**

- Hospedagem com URL fixa (hoje o webhook depende de um túnel temporário)
- Remover o webhook do repositório quando o projeto é excluído

---

## Como fazer um deploy

Instale o [cloudflared](https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/downloads/) e o Python 3.

1. Com o backend rodando, abra o túnel em outro terminal, na raiz do projeto: `python infra/scripts/tunnel.py` (no Linux, `python3`). Ele expõe somente o webhook; espere a mensagem "Túnel pronto" (cerca de 2 minutos).
2. No painel, entre com o GitHub.
3. Cadastre o projeto, escolhendo o repositório e a **porta interna**, que é a porta em que a aplicação escuta dentro do contêiner (em geral, a do `EXPOSE` do `Dockerfile`: `80` para nginx). O repositório precisa de um `Dockerfile` na raiz ou em `frontend/`.
4. Clique em **Fazer Deploy**. O Terabits cria o workflow (se não existir) e o webhook no repositório, usando o seu login.

A VPS baixa a imagem sem autenticação, então o pacote no GHCR precisa ser público. Depois de subir o contêiner, a plataforma consulta `/health` (ou `/`); se não houver resposta, a versão anterior volta.

### Problemas comuns

| Sintoma | Causa provável | Como resolver |
| :--- | :--- | :--- |
| "Não passou na verificação de saúde (sem resposta na porta N)" | A porta interna do projeto não é a porta em que a aplicação escuta, ou a aplicação não iniciou | Ajuste em **Configurações > Porta interna**, salve e faça um novo deploy |
| Deploy parado em "Em fila" | Túnel fechado ou fora do ar | Reinicie o `tunnel.py` e dispare um novo deploy |
| Backend não conecta ao banco (`localhost:5432 refused`) | O PostgreSQL do Docker está na porta 5434 | Defina `DB_PORT=5434` |

---

> **Atenção:** a VPS simulada usa o Docker da sua máquina, o que dá a ela privilégios elevados. Use apenas em desenvolvimento.

---

## Mais informações

- [Backend: endpoints e testes](backend/README.md)
- [Frontend: passo a passo detalhado e problemas comuns](frontend/README.md)
- [VPS simulada: acesso e logs](infra/vps-simulada/README.md)

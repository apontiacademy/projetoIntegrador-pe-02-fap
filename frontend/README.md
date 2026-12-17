# Terabits: como rodar o projeto na sua máquina (back-end + front-end)

Este guia mostra como subir **o banco de dados, o back-end (Java/Spring Boot) e o front-end (React)** para testar a integração completa.

Ordem obrigatória: **Docker aberto → infraestrutura (Docker Compose) → back-end → front-end.**

---

## 1. O que precisa estar instalado

| Ferramenta | Versão | Para quê |
|---|---|---|
| **Docker Desktop** | atual | Banco PostgreSQL e a VPS simulada |
| **Java (JDK)** | 21 | Back-end Spring Boot |
| **Node.js** | 20.19 ou superior (ou 22+) | Front-end |
| **Git** (ou GitHub Desktop) | atual | Baixar o projeto |

Para conferir no terminal:

```powershell
docker --version
java -version
node -v
git --version
```

---

## 2. Baixar o projeto e entrar na branch do front

```powershell
git clone <URL-DO-REPOSITORIO>
cd <pasta-do-repositorio>
git checkout feature/testeVictorFrontend
```

No GitHub Desktop: clone o repositório, depois clique em **Current Branch** e escolha `feature/testeVictorFrontend`.

---

## 3. Abrir o Docker Desktop (importante)

Abra o **Docker Desktop** e espere aparecer **"Engine running"** (canto inferior esquerdo). Sem isso, o `docker compose` falha com o erro `failed to connect to the docker API ... dockerDesktopLinuxEngine`.

Confira:

```powershell
docker version
```

Precisam aparecer as seções **Client** e **Server**.

---

## 4. Subir a infraestrutura (Docker Compose)

Na **raiz do projeto**:

**4.1. Gerar a chave SSH da VPS simulada (só na primeira vez).** Primeiro veja se ela já existe:

```powershell
dir infra/keys
```

Se não existir `id_ed25519`, gere (tudo em uma linha):

```powershell
mkdir infra/keys
ssh-keygen -t ed25519 -f infra/keys/id_ed25519 -N '""'
```

> Nunca faça commit da chave privada `id_ed25519`.

**4.2. Subir os containers:**

```powershell
docker compose up -d
docker compose ps
```

O `ps` deve mostrar o **PostgreSQL** e a **vps-simulada** com status `running`. Na primeira vez as imagens são baixadas e pode demorar.

---

## 5. Rodar o back-end

Em um terminal, a partir da raiz do projeto:

```powershell
cd backend
$env:DB_PORT=5434
./mvnw spring-boot:run
```

- O banco do Docker fica na porta **5434**, por isso o `DB_PORT=5434`.
- Esse comando vale só para o terminal em que foi digitado. Se abrir outro terminal, digite de novo.
- Linux/Mac: `DB_PORT=5434 ./mvnw spring-boot:run`
- Espere aparecer **"Started ... Application"**. **Deixe esse terminal aberto.**
- Documentação da API (Swagger): <http://localhost:8080/swagger-ui.html>

---

## 6. Rodar o front-end

Abra **outro terminal** (o do back precisa continuar rodando), a partir da raiz do projeto:

```powershell
cd frontend
npm install
npm run dev
```

- O `npm install` só é necessário na primeira vez (ou quando o `package.json` mudar).
- Abra no navegador: <http://localhost:5173>
- O front fala com o back em `http://localhost:8080/api`. Para mudar, crie `frontend/.env` com `VITE_API_URL=http://localhost:8080/api` (não commite esse arquivo).

---

## 7. Testar a integração

Não existe usuário pronto no banco, então:

1. Na tela de login, clique em **Criar conta** e cadastre um usuário (senha com no mínimo 6 caracteres).
2. Clique em **+ Novo Projeto** e preencha:
   - Nome do projeto (o slug é gerado sozinho);
   - Repositório no formato `dono/repositorio` (ex.: `minha-org/api-clientes`);
   - Branch (`main`), workflow (`deploy.yml`) e porta interna do container (ex.: `8080`).
3. Abra o projeto e confira as abas: **Visão Geral, Variáveis, Histórico, Logs e Configurações**.
4. Em **Variáveis**, adicione uma variável. O valor nunca volta da API, aparece só `••••••••`.
5. Clique em **Fazer Deploy**.

**Sobre o deploy:** o deploy de verdade depende do GitHub Actions e do token do GitHub configurado no back-end (`GITHUB_TOKEN`), além de o GitHub conseguir chamar o webhook do back (`/api/webhooks/github`) por uma URL pública. Sem isso, o deploy fica em **"Em fila"**. Isso é esperado no ambiente local e não é erro do front. O restante (cadastro, listagem, variáveis, histórico) funciona normalmente.

**Limitações atuais** (a API ainda não tem as rotas): **editar** e **excluir** projeto ficam somente leitura ou desabilitados no front.

---

## 8. Problemas comuns

| Sintoma | Causa provável | Solução |
|---|---|---|
| `failed to connect to the docker API ... dockerDesktopLinuxEngine` | Docker Desktop fechado | Abrir o Docker Desktop e esperar "Engine running" |
| Back falha com erro `PGStream` / `Connection refused` | Postgres fora do ar ou porta errada | `docker compose ps`; subir com `docker compose up -d`; usar `$env:DB_PORT=5434` no mesmo terminal |
| Front mostra "Não foi possível conectar à API" | Back-end não está rodando | Subir o back (passo 5) e conferir o Swagger |
| `ssh-keygen` mostra uma lista de opções | Comando digitado incompleto | Rodar tudo em uma linha, como no passo 4.1 |
| Front volta sozinho para o login | Sessão expirada | Entrar de novo |
| Página sem estilo ou erro no `npm run dev` | Dependências não instaladas | `cd frontend`, `npm install` e `npm run dev` de novo |
| `npm run dev` diz que não acha o `package.json` | Terminal na pasta errada | Entrar em `frontend` antes (`cd frontend`) |

---

## 9. Parar tudo

- Front e back: `Ctrl + C` em cada terminal.
- Containers: na raiz do projeto, `docker compose down`. Isso mantém os dados do banco. **Não use `-v`**, a menos que queira apagar o banco.

---

## 10. Resumo rápido (depois da primeira vez)

```powershell
# 1. Abrir o Docker Desktop e esperar "Engine running"

# 2. Na raiz do projeto
docker compose up -d

# 3. Terminal 1: back-end
cd backend
$env:DB_PORT=5434
./mvnw spring-boot:run

# 4. Terminal 2 (a partir da raiz): front-end
cd frontend
npm run dev
```

Front: <http://localhost:5173> · API: <http://localhost:8080> · Swagger: <http://localhost:8080/swagger-ui.html>

---

## Tecnologias do front-end

React, TypeScript, Vite, Tailwind CSS e React Router, consumindo a API REST do back-end (Java 21, Spring Boot, PostgreSQL) com autenticação JWT.
# Teraploy

Painel privado do Teraploy em React, TanStack Start, TypeScript e Tailwind. Sessões, equipes, repositórios e deploys vêm da API Java.

## Rodar localmente

Use Node.js 24 com npm. O comando `npm ci` instala as versões registradas no `package-lock.json`.

```powershell
npm ci
npm run dev
```

Inicie também a API Java com `APP_ORIGIN` igual à origem do Vite. O servidor do painel encaminha `/api/v1` para `TERAPLOY_API_URL` (padrão `http://127.0.0.1:3000`). Para o ambiente completo, use o [Compose da raiz](../../README.md#primeiro-acesso).

## Validar e iniciar a versão de produção

```powershell
npm audit --package-lock-only --include=dev --audit-level=high
npm run lint
npm run typecheck
npm test
npm run build
node .output/server/index.mjs
```

O servidor de produção aceita as variáveis de ambiente HOST e PORT. O frontend pode ser editado e executado localmente sem credenciais do Lovable.

## Integração com o projeto principal

O Dockerfile expõe a porta 8080 e a rota `/health` identifica o commit. Execute `npm run api:types` após alterar o [OpenAPI](../backend/openapi.json). A CI compara o resultado com `src/api/schema.d.ts`.

O servidor mantém as credenciais do GitHub. O painel recebe apenas o estado da conexão, a lista pessoal paginada e os repositórios habilitados por equipe. O formulário mantém a etapa obrigatória de configuração de variáveis. O rascunho permanece em memória durante o cadastro. Tema e tipografia permanecem locais neste dispositivo.

Confira o [roteiro do primeiro deploy](../../README.md#primeiro-deploy-pelo-painel).

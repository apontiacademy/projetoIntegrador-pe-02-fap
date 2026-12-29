# API REST do FullFast

[Voltar ao README](../README.md) · [Arquitetura](ARCHITECTURE.md) · [Segurança](SECURITY.md) · [Validação](VALIDATION.md)

Inventário de **19 operações de negócio e saúde**, em 6 controllers do backend. Baseline do código: `6b8e3d7`, conforme revisão documental `67e0c47` de 28/12/2026.

Base local: `http://localhost:8080`. Swagger: `http://localhost:8080/swagger-ui.html`. Especificação: `http://localhost:8080/v3/api-docs` quando a API está em execução. O frontend usa o proxy `/api`.

## 1. Autenticação e autorização

O login utiliza GitHub OAuth: o frontend obtém código de autorização; o backend troca o código pelo token do GitHub, consulta o usuário, cifra o token externo antes da persistência e retorna um JWT da plataforma com resumo do usuário e expiração. As chamadas protegidas utilizam:

```http
Authorization: Bearer <JWT_DO_FULLFAST>
```

Não utilize token GitHub no lugar do JWT da plataforma. As rotas de login e saúde pública não exigem JWT. As operações protegidas requerem autenticação; para recursos com proprietário, os serviços verificam a associação ao usuário. Escopos do GitHub também condicionam o acesso e a automação em repositórios.

## 2. Inventário de operações

| ID | Método | Caminho | Finalidade | Acesso |
|---:|---|---|---|---|
| 1 | POST | `/api/auth/github` | Trocar código OAuth e criar sessão lógica por JWT | Público |
| 2 | GET | `/api/auth/me` | Consultar resumo do usuário autenticado | JWT |
| 3 | GET | `/api/github/repos` | Listar repositórios autorizados da conta | JWT |
| 4 | POST | `/api/github/repos/import` | Importar repositório para gestão na plataforma | JWT |
| 5 | GET | `/api/applications` | Listar aplicações do usuário | JWT |
| 6 | POST | `/api/applications` | Criar aplicação | JWT |
| 7 | GET | `/api/applications/{id}` | Consultar aplicação | JWT |
| 8 | PUT | `/api/applications/{id}` | Atualizar aplicação | JWT |
| 9 | DELETE | `/api/applications/{id}` | Excluir aplicação | JWT |
| 10 | GET | `/api/applications/{applicationId}/env` | Listar variáveis com valor mascarado | JWT |
| 11 | POST | `/api/applications/{applicationId}/env` | Cadastrar ou atualizar variável pela chave | JWT |
| 12 | PUT | `/api/applications/{applicationId}/env/{envId}` | Atualizar variável por identificador | JWT |
| 13 | DELETE | `/api/applications/{applicationId}/env/{envId}` | Remover variável | JWT |
| 14 | POST | `/api/applications/{applicationId}/deploy` | Solicitar deploy e iniciar orquestração | JWT |
| 15 | GET | `/api/applications/{applicationId}/deployments` | Listar histórico de deploys | JWT |
| 16 | GET | `/api/deployments/{deploymentId}` | Consultar detalhes e estado de deploy | JWT |
| 17 | POST | `/api/deployments/{deploymentId}/rollback` | Criar operação de rollback | JWT |
| 18 | GET | `/api/applications/{applicationId}/logs` | Consultar últimas linhas dos logs | JWT |
| 19 | GET | `/api/health` | Consultar saúde da API FullFast | Público |

Para logs, o parâmetro de consulta `lines` tem valor padrão 100. A API de variáveis mascara o valor retornado como `********`. Para deploy e rollback o controller retorna **202 Accepted**, indicando aceitação da operação, não confirmação de aplicação online.

A especificação OpenAPI em execução e os DTOs da versão avaliada são a referência para campos obrigatórios, validações e schemas de request/response. Este inventário não inventa contratos JSON para controllers cujos DTOs não foram exportados.

## 3. Fluxo de integração

1. Realizar OAuth GitHub pelo frontend e obter o JWT FullFast.
2. Consultar repositórios autorizados e importar um projeto compatível; alternativamente cadastrar a aplicação.
3. Configurar porta interna, workflow e variáveis conforme o repositório.
4. Solicitar deploy por POST; utilizar o ID numérico de deployment para acompanhar seu estado. O UUID de correlação do workflow é outro identificador do domínio.
5. Consultar GET de deployment até estado final; verificar também a aplicação pela porta externa.
6. Consultar logs ou solicitar rollback com o ID numérico do deployment desejado.

## 4. Códigos e tratamento de erros

| Código | Semântica no contrato |
|---|---|
| 200 | Consulta bem-sucedida (incluindo login e resumo do usuário). |
| 202 | Deploy ou rollback aceito para monitoramento/execução. |
| 400 | Requisição inválida, por exemplo, parâmetros ou variáveis rejeitados. |
| 401 | JWT ausente ou inválido em operação protegida. |
| 403 | Acesso negado; serviços exportados verificam propriedade dos recursos. |
| 404 | Recurso não encontrado ou não acessível em consultas restritas por proprietário. |
| 409 | Conflito, por exemplo, deploy ativo, ausência de versão anterior ou duplicidade de chave em atualização. |
| 502 | Falha em integração externa, conforme contrato de deploy e logs. |

Os códigos acima consolidados não são aplicáveis a todas as rotas. A resposta de 401/403 gerada por SecurityConfig contém timestamp, status, error, message, path e details. A gestão de erros de negócio é tratada também pelo handler global.

## 5. Rotas auxiliares (fora da contagem de 19)

| Método/caminho | Acesso conforme SecurityConfig |
|---|---|
| GET `/v3/api-docs/**`, `/swagger-ui/**`, `/swagger-ui.html` | Público |
| GET `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` | Público |
| GET `/actuator/info`, `/actuator/prometheus` | Autenticado, se exposto pela configuração Actuator |
| Demais `/actuator/**` e `/h2-console/**` | Negado |

## 6. Verificação rápida em PowerShell

Executar apenas contra uma instância local autorizada. A API deve estar ativa.

```powershell
$base = "http://localhost:8080"
Invoke-RestMethod "$base/api/health"
$spec = Invoke-RestMethod "$base/v3/api-docs"
$spec.paths.PSObject.Properties.Name
```

Consultar o comportamento de acesso anônimo (esperado 401):

```powershell
try {
    Invoke-RestMethod "$base/api/auth/me" -ErrorAction Stop
} catch {
    [int]$_.Exception.Response.StatusCode
}
```

Para testar rotas protegidas, utilizar o fluxo OAuth e Swagger em laboratório, sem publicar ou gravar o JWT em evidências. A matriz de validação de autenticação e propriedade está em [SECURITY.md](SECURITY.md).

# Teraploy — ESLint, Trivy e Spring MVC

**13 de dezembro de 2026 · Marco 1 · TB-002, TB-006 e TB-051**

A análise cobre o painel React em `apps/frontend` e o JAR da API Java 21 em `apps/backend`. A base é `develop` em `54911d5` mais as alterações locais da reformulação. Os números abaixo identificam essa revisão, antes dos commits de separação.

| Verificação | Resultado | Decisão para a revisão |
| --- | --- | --- |
| ESLint 9.39.5 com Node 24.24.0 | 0 erros e 12 avisos em 10 arquivos | Organizar as exportações em uma alteração própria do painel. |
| Trivy 0.69.3 no JAR | 16 achados altos ou críticos antes das atualizações, 2 depois | Revisar os dois avisos de Spring MVC e definir a atualização do framework. |
| Testes funcionais locais | 19 no painel e 3 no backend, sem testes pulados | Repetir na CI. Esses testes não comprovam ausência de vulnerabilidades. |

## 1. ESLint e Fast Refresh

A regra [react-refresh/only-export-components](https://github.com/ArnaudBarre/eslint-plugin-react-refresh) está configurada como aviso em [eslint.config.js](../apps/frontend/eslint.config.js). Os módulos abaixo exportam componentes React junto com hooks, funções, listas ou estilos. Durante o desenvolvimento, uma edição pode recarregar módulos dependentes e perder o estado da tela. O lint não demonstrou um defeito em produção nem uma falha no botão de voltar.

Os caminhos da tabela são relativos a [apps/frontend/src/components](../apps/frontend/src/components). As linhas indicam as exportações no momento da análise.

| Arquivo | Linha e símbolo | Ajuste sugerido |
| --- | --- | --- |
| `tp/back-link.tsx` | 78 · `useNavigationTrail` | Extrair o hook e seu contexto. Conferir a volta à página anterior com filtros. |
| `tp/project-draft.tsx` | 5 · `useSources`, 45 · `useDraft` | Separar hooks e contexto do `DraftProvider`. Testar o retorno ao cadastro com o rascunho preservado. |
| `tp/team-access.tsx` | 66 · `useTeam` | Separar o consumo do contexto do componente provedor e revisar permissões. |
| `tp/ui.tsx` | 11 · `meta`, 274 · `nav` | Mover metadados e navegação para módulos TypeScript próprios. |
| `ui/badge.tsx` | 32 · `badgeVariants` | Extrair as variantes de estilo do selo. |
| `ui/button.tsx` | 49 · `buttonVariants` | Extrair as variantes de estilo do botão. |
| `ui/form.tsx` | 163 · `useFormField` | Mover hook e contextos compartilhados para um módulo sem JSX. |
| `ui/navigation-menu.tsx` | 111 · `navigationMenuTriggerStyle` | Separar a função de estilo do gatilho do menu. |
| `ui/sidebar.tsx` | 743 · `useSidebar` | Separar hook e contexto da barra lateral. Testar menu móvel e desktop. |
| `ui/toggle.tsx` | 42 · `toggleVariants` | Extrair as variantes do controle de alternância. |

**Critério de aceite.** Atualizar quem importa cada símbolo, preservar uma instância por contexto e evitar reexportar o hook pelo mesmo arquivo de componentes. Executar lint, tipos e testes. No servidor de desenvolvimento, editar um componente com o cadastro preenchido e verificar se a tela mantém os valores. A meta é zero avisos sem desativar a regra.

## 2. Trivy e dependências da API

O scanner analisou as dependências empacotadas no JAR da API daquele marco, com filtro para severidades alta e crítica. A verificação não cobre o sistema operacional da imagem, a VPS ou problemas de severidade inferior. A primeira tentativa com `trivy fs` não reconheceu arquivos Java. A contagem válida vem de `trivy rootfs`, com resultado do tipo `jar`.

| Componente | Antes | Após a atualização | Achados antes → depois |
| --- | --- | --- | --- |
| Jackson Core e Databind | 2.21.4 | 2.21.10 | 5 → 0 |
| Tomcat Embedded Core | 10.1.55 | 10.1.63 | 6 → 0 |
| Bouncy Castle | 1.84 | 1.87 | 2 → 0 |
| Driver JDBC do PostgreSQL | 42.7.11 | 42.7.15 | 1 → 0 |
| Spring Web MVC | 6.2.19 | 6.2.19 | 2 → 2 |

As versões estão no [pom.xml](../apps/backend/pom.xml). Spring Boot 3.5.16 gerencia a versão de Spring MVC. O Trivy identifica uma versão afetada no pacote. A aplicabilidade à API depende de como o código usa o framework.

## 3. O papel do Spring MVC no Teraploy

Spring MVC é a camada do Spring que recebe requisições HTTP e as encaminha ao método Java responsável pela rota. A sigla significa **Model, View, Controller**. O modelo representa os dados, o controlador coordena a requisição e a visão pode renderizar uma página. No Teraploy, quem desenha a interface é o React. Os [controladores REST](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-methods/responsebody.html) do backend escrevem os dados no corpo da resposta, normalmente em JSON.

Por exemplo, ao receber `GET /api/v1/projects`, o Spring MVC encaminha a requisição para `ProjectsController.list`. Esse método recebe filtros e paginação, chama `ProjectsService.list` e devolve os dados. O Spring Security participa da proteção das requisições, e `ApiErrors` padroniza respostas de erro. Esse fluxo descreve a API disponível. O painel ainda usa dados de demonstração.

### Alertas de Spring MVC 6.2.19

| Aviso | Trivy | Spring | Condição descrita pelo fornecedor | Evidência no Teraploy |
| --- | --- | --- | --- | --- |
| [CVE-2026-47884](https://spring.io/security/cve-2026-47884/) | Crítica | Média | Uso de `XsltView` com rota abrangente `/**` que renderiza uma tela sem nome de visão explícito. | Nenhuma configuração de visão XSLT ou renderização correspondente foi encontrada. |
| [CVE-2026-47890](https://spring.io/security/cve-2026-47890/) | Crítica | Baixa | Envio de fragmentos de tela por Server-Sent Events (SSE) com conteúdo controlado por terceiros. | Não foram encontrados fluxos SSE que entreguem fragmentos de tela. Reavaliar antes de implementar logs em tempo real. |

A análise dos [controladores da API](../apps/backend/src/main/java/br/com/teraploy/api) identificou quatro classes com `@RestController` e tratamento de erros com `@RestControllerAdvice`. Não foram observadas as condições descritas nos dois boletins. **As duas vulnerabilidades continuam presentes no inventário da dependência.**

### Decisão que cabe à revisão

A [CI proposta](../.github/workflows/CI.yml) registra avisos para esses dois identificadores apenas em `spring-webmvc` 6.2.19 quando a busca textual não encontra indícios dos recursos afetados. Os outros achados altos e críticos bloqueiam o job. Uma busca textual pode não detectar configuração indireta ou código de terceiros.

- [ ] P3 deve avaliar a exceção antes do merge. Se a equipe não aceitar o risco residual, manter o bloqueio até atualizar o conjunto Spring.
- [ ] Registrar responsável e prazo para reavaliar a exceção. Reabrir a análise se forem introduzidas views, XSLT ou transmissões SSE.
- [ ] Planejar a atualização compatível de Spring Boot e Spring Framework. Os dois boletins indicam correção em 6.2.20 sob suporte empresarial e 7.0.9 na linha aberta. Conferir a compatibilidade do conjunto antes de mudar de versão principal.
- [ ] Gerar novo JAR, repetir testes com PostgreSQL e verificar que os dois identificadores saíram do relatório antes de retirar a exceção.

## 4. Como reproduzir

Na raiz, com JDK 21, Node 24 e Docker disponíveis, use o PowerShell. O primeiro bloco reinstala as dependências locais do painel pelo lockfile.

```powershell
Push-Location apps/frontend
npm ci
npm run lint
npm run typecheck
npm test
Pop-Location
```

O segundo bloco gera o JAR com testes de integração e confere se o Trivy reconheceu o formato Java. A versão do scanner e o digest correspondem aos da CI. A base de vulnerabilidades pode mudar entre execuções.

```powershell
.\scripts\verify-java.ps1
$scanner = 'aquasec/trivy:0.69.3@sha256:bcc376de8d77cfe086a917230e818dc9f8528e3c852f7b1aff648949b6258d1c'
$resultado = docker run --rm -v "${PWD}/apps/backend/target:/artifacts:ro" $scanner rootfs --scanners vuln --severity HIGH,CRITICAL --format json --no-progress --offline-scan /artifacts
if ($LASTEXITCODE) { throw 'O Trivy falhou.' }
$jars = ($resultado | ConvertFrom-Json).Results | Where-Object Type -eq 'jar'
if (!$jars) { throw 'O Trivy não identificou o JAR.' }
$jars.Vulnerabilities | Select-Object PkgName,InstalledVersion,VulnerabilityID,Severity,FixedVersion
```

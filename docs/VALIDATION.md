# Validação, evidências e indicadores

[Voltar ao README](../README.md) · [Arquitetura](ARCHITECTURE.md) · [API](API.md) · [Segurança](SECURITY.md)

**Produto:** FullFast | **Equipe:** TeraFast | **Projeto Integrador FAP 2026**

Esta documentação diferencia resultados medidos, relatos de integrantes, inventário de código e objetivos futuros. Data de consolidação: 28/12/2026.

## 1. Rastreabilidade

| Referência | Finalidade |
|---|---|
| `79dc9b90b161153c0da49f6720e7b7fa7457e182` (modelo-tester) | Baseline histórica das auditorias de segredos e testes criptográficos. |
| `6b8e3d77ef4c4b827ec8f1e39c0292fe4dffd076` | Baseline funcional da validação integrada do MVP e referência de main/develop no inventário. |
| `67e0c47d33ac7257ee92b7320ca58fb6e03e1bf2` | Revisão documental da coleta do inventário técnico de 28/12. |
| `462062ac66ecb4eafbfc46a8daddd5ddc4e464af` | Commit da aplicação de demonstração alinhado ao contrato do deploy. |

Os resultados obtidos em dezembro não constituem nova execução de testes no commit documental. Novas versões precisam de validação de regressão.

## 2. Indicadores medidos e reportados

### Validação integrada e segurança (Alexsandra Tavares)

| Evidência | Resultado | Escopo |
|---|---|---|
| CryptoServiceTest | 14 aprovados, 0 falhas, 0 erros, 0 ignorados; 0,842 s; exit code 0 | Testes unitários AES-GCM em Java 25, baseline 79dc9b9, 17/12. |
| Testes da aplicação de demonstração | 7/7 aprovados | Testes Python locais (Flask): home, health, version, ambiente, não exposição de segredo, falta de segredo e rota inválida. |
| GitHub Actions | 37 s, conclusão success | Workflow da aplicação cliente, execução 50222025274; não é tempo total de deploy. |
| Aplicação publicada | Porta 4005; HTTP health healthy; versão 1.0.0 | Validação local em execution server Docker-in-Docker. |
| Arquivo remoto de ambiente | Permissão 600 | Evidência via stat no diretório da aplicação. |
| Diretório remoto | Permissão 700 | Evidência via stat no ambiente remoto. |
| Runtime de demo | Imagem GHCR, container em execução saudável | Dockerfile da aplicação de demonstração e execução observada; não generalizável a todos os clientes. |

Registro verificável: [repositório da aplicação de demonstração](https://github.com/alexsabrasil/fullfast-demo-app) e [execução do GitHub Actions 50222025274](https://github.com/alexsabrasil/fullfast-demo-app/actions/runs/50222025274).

A imagem de laboratório Java registrada foi Eclipse Temurin 25 JDK com digest `sha256:a3004be8af9de358fb952d3535a3c3475d16d32430b9dff29f91a6fb8f9c8677`. A fixação por digest melhora a rastreabilidade do ambiente de testes.

### Resultados reportados pela equipe

| Indicador | Resultado reportado | Qualificação |
|---|---|---|
| Testes do backend | 142 no README anterior; outro relato individual registrou 141 | Contagens de relatórios distintos. A suíte completa não foi reexecutada nesta revisão para reconciliar a diferença. |
| Integração SSH/SFTP/Docker | 34 | Contagem reportada; pode estar incluída nos totais gerais. Não somar. |
| Deploy ponta a ponta | Aproximadamente 55 s | Medição pontual reportada em validação da equipe. |
| Deploy v1 | 57,13 s | Relato de validação de versão. |
| Deploy v2 | 61,34 s | Relato de validação de versão. |
| Rollback | 19,34 s | Relato de recuperação de versão. |

Os tempos são medições pontuais em cenários específicos, não benchmarks comparativos, redução comprovada nem SLA. Os resultados de testes têm escopos distintos: não somar totais, nem interpretar os 14 testes criptográficos como uma auditoria de toda a plataforma.

## 3. Auditoria de segredos

A auditoria complementar usou Gitleaks em container fixado por digest, com relatórios redigidos e repositório bare local separado. A baseline histórica tinha 56 commits alcançáveis: 32 sem merge e 24 merges. O log do scanner reportou 32 commits analisados e quatro alertas de regra genérica de chave de API; exit code 1. A triagem identificou dois alertas de amostras de configuração compatíveis com falsos positivos reproduzidos no laboratório e dois valores fixos históricos de teste em CI, declarados fictícios no commit. Isso não comprova uso em produção. A varredura das alterações de merge não foi demonstrada; portanto não declarar histórico completo livre de segredos.

No snapshot de diretório, dois alertas foram triados em laboratório. Evidências com valores ou referência de credenciais devem permanecer em local de acesso restrito; a documentação pública contém apenas resultados agregados. A verificação deve ser repetida sobre a versão final e integrada à política de segurança se aprovada pela equipe.

## 4. Divergência funcional identificada

**FF-FUNC-001 — integridade de variáveis no fluxo até o runtime.**

Na aplicação de demonstração, o endpoint de status retornou o nome da variável de ambiente em vez do valor de teste esperado, enquanto a presença do segredo foi indicada como verdadeira. As permissões do arquivo e do diretório estavam corretas. Isso não identifica por si só uma falha na criptografia nem demonstra qual componente originou o valor divergente.

Reteste recomendado:

1. Usar variável não sensível com valor sintético, distinto do nome da chave.
2. Registrar entrada e resultado esperado; cadastrar no painel, executar novo deploy e verificar seu estado.
3. Conferir o valor efetivo pela aplicação de teste, sem imprimir segredos reais nem conteúdo integral do .env.
4. Avaliar painel, API, persistência cifrada, geração do arquivo e runtime, isolando o ponto de divergência.
5. Repetir com valor alterado, redeploy e rollback; documentar se as variáveis vigentes são reaplicadas.

Estado: aberto para investigação/reteste; não classificado como vulnerabilidade confirmada.

## 5. Metodologia para próximos testes

| Indicador | Método | Estado |
|---|---|---|
| Tempo de deploy | Timestamp da solicitação aceita até resposta HTTP válida da aplicação; registrar também fila/build/execution | Parcial: tempos pontuais reportados, sem comparação controlada |
| Etapas manuais | Contar ações humanas necessárias no mesmo cenário convencional e FullFast após preparo do ambiente | Pendente |
| Reprodutibilidade | Recriar ambiente com Compose e mesmas configurações não sensíveis, registrar sucesso em máquinas distintas | Parcial: ambiente integrado validado localmente |
| Confiabilidade | Executar série de deploys e calcular sucessos / tentativas × 100; separar falha de build e execução | Pendente série repetida |
| Recursos | Capturar CPU, memória, armazenamento e número de containers com carga definida | Pendente |
| Custo | Levantar custos efetivos de infraestrutura, serviços e operação; declarar escopo e moeda | Pendente; sem afirmar custo zero |
| Segurança | Matriz de controles positivos e negativos, triagem de scanners e status de correção | Parcial: evidências criptográficas e de permissões; retestes pendentes |

## 6. Reprodução mínima

Com Docker ativo, na raiz do repositório oficial e após configuração conforme o [README](../README.md):

```powershell
git rev-parse HEAD
git status --short
docker compose ps
docker compose images
Invoke-RestMethod "http://localhost:8080/api/health"
```

Após login e novo deploy de uma aplicação compatível, substitua a porta pela porta realmente alocada. As rotas abaixo são da aplicação de demonstração, não contratos universais das aplicações FullFast.

```powershell
$port = 4005
Invoke-RestMethod "http://localhost:$port/health"
Invoke-RestMethod "http://localhost:$port/api/version"
Invoke-RestMethod "http://localhost:$port/api/status"
```

Verificar logs no painel e comparar execução do GitHub Actions correspondente, status do deployment e resposta HTTP. Não extrapolar resultados da aplicação de demo para todas as imagens ou tecnologias.

Para a suíte Java, com JDK 25:

```powershell
Set-Location back-end/api
.\mvnw.cmd -B -ntp -Dtest=CryptoServiceTest test
```

A configuração de integração SSH requer o servidor de execução ativo e as propriedades do ambiente de testes. Para a suíte completa, seguir as instruções do [README](../README.md).

## 7. Critérios para entrega e evolução

- Registrar versão e ambiente da demonstração final; validar login, importação, deploy, logs e rollback.
- Confirmar a identidade visual FullFast/TeraFast no frontend após integração das alterações dos responsáveis.
- Reexecutar as validações pendentes de variáveis e autenticação/autorização; preservar resultados redigidos.
- Documentar como futuro: escolha de infraestrutura multi-cloud, comparação de custos (FinOps), RBAC, login por e-mail, políticas adicionais de DevSecOps e endurecimento do runtime.

O valor da solução está na centralização e automação de etapas e no uso de controles de segurança demonstráveis. Ganhos quantitativos dependem de comparação controlada e evidência.

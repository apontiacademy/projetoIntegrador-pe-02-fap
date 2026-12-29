# Segurança e DevSecOps

[Voltar ao README](../README.md) · [Arquitetura](ARCHITECTURE.md) · [API](API.md) · [Validação](VALIDATION.md)

Escopo: FullFast, MVP acadêmico da equipe TeraFast. Revisão de código baseada no inventário da revisão `67e0c47`, 28/12/2026, que documenta a base funcional `6b8e3d7`. Testes anteriores têm baselines próprios. Este documento descreve controles e limitações, não certifica a segurança da aplicação.

## 1. Fronteiras de confiança

| Fluxo | Dados sensíveis | Controle verificado no código/configuração |
|---|---|---|
| Navegador → API | Código OAuth, JWT e valores de configuração | Spring Security, autenticação por JWT, autorização por proprietário nos serviços revisados. |
| API → GitHub | Token de acesso externo | Token cifrado na persistência e decifrado quando necessário à integração. |
| API → PostgreSQL | Identidade, metadados e segredos | Cifragem AES-256-GCM dos valores sensíveis tratados por CryptoService. |
| API → Execution Server | Chaves SSH, comandos e arquivo de ambiente | SSHJ, validação de host por known_hosts, autenticação por chave, SFTP e restrições de nomes/portas. |
| Execution Server → GHCR | Referência de imagem | Pull da imagem correspondente à tag do deployment; acesso privado requer credenciais próprias. |
| Runtime | Variáveis de ambiente em texto utilizável | Arquivo com permissão restritiva; valor é entregue em claro ao container, não cifrado em runtime. |

## 2. Identidade e autenticação

| Controle | Implementação |
|---|---|
| Login | AuthController, AuthService e GitHubAuthClient: troca de código OAuth; identificação do usuário pelo GitHub ID; persistência do token externo cifrado. |
| Sessão | JwtService usa JJWT, HMAC com chave derivada dos bytes UTF-8 de JWT_SECRET, claims subject (ID), login, iat e exp, assinatura e validação de token. |
| Expiração | JWT_EXPIRATION_MS com valor padrão de 86.400.000 ms (24 horas); configurável. |
| Proteção de rotas | SecurityConfig: sessão STATELESS, filtro JWT, sem form login/HTTP Basic; CSRF desabilitado; frame-options deny, 401/403 JSON. |
| Autorização | Serviços revisados de deployment, rollback e variáveis verificam propriedade do recurso; a efetividade transversal ainda exige teste com dois usuários. |

O inventário não identifica RBAC implementado, refresh token ou revogação/denylist de JWT comprovada. Redis provisionado não é evidência desses recursos. A estratégia de armazenamento do JWT pelo cliente, CSRF no fluxo OAuth, CORS, escopos externos e resistência a abuso requerem revisão específica.

## 3. Criptografia dos dados

`CryptoService` utiliza `AES/GCM/NoPadding`, chave de 256 bits (32 bytes após decodificação Base64), IV aleatório de 12 bytes gerado por SecureRandom e tag de autenticação de 16 bytes (128 bits). O resultado separa ciphertext, IV e tag, codificados em Base64. A decriptação exige campos válidos, comprimentos corretos e autenticidade da mensagem. O serviço limpa alguns buffers de bytes após uso; isso não garante eliminação completa de segredos da memória Java.

```mermaid
flowchart LR
    V["Variável / token GitHub"] --> C["CryptoService: AES-256-GCM"]
    K["Chave mestra (fora do Git)"] --> C
    C --> D[("Ciphertext + IV + tag")]
    D --> R["Decifrar para uso autorizado"]
    R --> S["Integração GitHub ou arquivo de runtime"]
```

`EnvVariableService` cifra os dados nas operações de escrita e retorna valor mascarado (`********`). `DeploymentExecutionService` monta o arquivo de ambiente com chaves validadas, rejeita caracteres de quebra de linha, retorno de carro e NUL nos valores entregues ao arquivo. O transporte SFTP é protegido por SSH; a configuração precisa estar em forma utilizável pelo Docker.

A chave mestra deve conter exatamente 32 bytes codificados em Base64. O JWT_SECRET é consumido como texto UTF-8 pelo JwtService, não decodificado como a chave AES. Gerar ambos separadamente usando entropia criptográfica; não reutilizar a chave de uma finalidade para a outra. Rotação de chaves, versionamento dos segredos, AAD e gestão centralizada de chaves não foram comprovados no inventário.

## 4. SSH, SFTP e execução de containers

- SshClient utiliza `loadKnownHosts` e `authPublickey` para autenticar o servidor e o cliente, com timeouts e limite de saída. OpenSSH é o serviço do lado do servidor; SSHJ é a biblioteca Java cliente.
- O sshd do laboratório usa chave de host ED25519, desabilita root, senha, teclado interativo, senhas vazias, forwarding e túnel. O usuário técnico permitido é legado de infraestrutura; sua denominação não é a identidade comercial do produto.
- SftpClient limita o arquivo de variáveis a 1 MiB, usa temporários local/remoto e remoção de temporários no fluxo previsto, define modo 700 no diretório e 600 no arquivo remoto antes da promoção.
- DockerRemoteClient valida slug, referência de imagem e portas; cria o container na rede configurada, com política de restart `unless-stopped`, arquivo de ambiente e entrada por porta.
- O backend Docker possui validações de usuário não root na sua CI. Isso não garante que toda imagem cliente execute como não root; o Dockerfile do cliente determina esse comportamento.
- O modo privilegiado do Execution Server e o acesso ao daemon Docker são capacidades elevadas. O Docker-in-Docker do MVP não deve ser tratado como sandbox de segurança multi-tenant.

## 5. Controles na esteira de entrega

| Controle | Estado |
|---|---|
| Backend CI | Compilação/testes Maven e validação de imagem (runtime, JAR, usuário não root e healthcheck). |
| Frontend CI | Instalação de dependências, lint, build e npm audit informativo; a auditoria configurada não bloqueia o pipeline. |
| Template dos clientes | Testes da aplicação antes de build/push, validação de inputs e permissões de workflow limitadas a leitura de conteúdo e escrita de pacotes. |
| Secret scanning | Gitleaks executado complementarmente pelo trabalho DevSecOps; integração de gate obrigatório na esteira oficial ainda não comprovada. |
| Análise de componentes e imagens | Recomendada para evolução; não apresentar como gate já integrado. |
| Revisão de código | PRs e separação de branches; exigência de proteção de branch deve ser confirmada no repositório oficial. |

A evidência de Gitleaks inclui alertas sujeitos a triagem, não uma declaração de ausência de segredos. Não publicar valores de chaves ou conteúdo integral dos relatórios em documentação pública. Ver metodologia em [VALIDATION.md](VALIDATION.md).

## 6. Hardening antes de produção

Os pontos abaixo são limites reconhecidos ou ações propostas, não alegações de exploração.

| Área | Ação recomendada |
|---|---|
| Banco e cache | Substituir autenticação trust do PostgreSQL e Redis sem senha do Compose local; restringir rede e definir credenciais distintas. |
| Transporte e rede | HTTPS/TLS, proxy reverso, limitação de interfaces expostas, políticas de firewall e configuração de CORS. No Compose raiz, API e frontend não estão explicitamente vinculados ao loopback. |
| Segregação de usuários | Testar autorização por recurso e aplicar RBAC conforme necessidades de negócio. Revisar permissões do token GitHub. |
| Infraestrutura | Remover dependência de execução privilegiada em ambiente de múltiplos clientes; aplicar isolamento, limites de CPU/memória, perfis de capabilities e políticas de segurança. |
| Artefatos | Validar imagens e dependências, preferir referências por digest, assinatura/proveniência e SBOM conforme arquitetura definida. |
| Segredos | Verificar rotação/revogação, política de retenção, segurança dos temporários e integridade dos valores até o runtime. Não versionar .env/chaves privadas. |
| Observabilidade | Estabelecer métricas, alertas, trilha de auditoria e sanitização de logs; validar exposição do Actuator e Swagger. |
| Disponibilidade | Readiness por HTTP quando aplicável, estratégia de substituição segura e plano de recuperação. |

ProductionConfigValidator aplica validações de configuração ao perfil de produção; isso não significa que a configuração Compose local, voltada ao perfil dev, cumpre essas condições. Não expor o laboratório diretamente à internet.

## 7. Matriz de testes a complementar

Executar em ambiente de laboratório autorizado, com contas e segredos sintéticos. Registrar resultado esperado, observado, versão e evidência; ocultar tokens e valores.

| ID | Cenário | Resultado esperado | Estado nesta revisão |
|---|---|---|---|
| SEC-01 | Rota protegida sem JWT | 401 | Previsto pelo código; retestar runtime |
| SEC-02 | JWT inválido/expirado | Rejeição 401 | Previsto; retestar runtime |
| SEC-03 | Dois usuários e recurso de outro proprietário | Acesso rejeitado (403/404 conforme rota) | Pendente teste integrado |
| SEC-04 | Lista de variáveis | Valor mascarado | Código identificado; retestar runtime |
| SEC-05 | Ciphertext, IV, tag e chave incorreta | Decriptação rejeitada | Testes unitários anteriores aprovados |
| SEC-06 | Identidade SSH não correspondente | Conexão rejeitada | Controle identificado; teste negativo pendente |
| SEC-07 | Entrega de variável sintética do cadastro ao container | Valor idêntico, sem divulgação em logs/API | Divergência observada; reteste pendente |
| SEC-08 | Logs e artefatos | Ausência de segredos sintéticos em saída pública | Pendente teste abrangente |
| SEC-09 | Scan de segredos e dependências | Triagem de alertas e política de bloqueio definida | Scan complementar parcial; gate futuro |

Divulgar resultados somente após execução e revisão. Restringir evidências internas a quem precisa conhecê-las.

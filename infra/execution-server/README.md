# FullFast - Execution Server

## 1. Objetivo

Infraestrutura de execução local desenvolvida pela equipe
TeraFast para o Projeto Integrador FullFast do programa FAP.

O servidor simula uma VPS responsável pela execução e pelo
gerenciamento das aplicações dos clientes da plataforma FullFast.

## 2. Tecnologias utilizadas

- Docker Engine 29.8.0
- Docker Compose
- Docker-in-Docker (DinD)
- Alpine Linux
- OpenSSH
- SFTP
- Shell Script

## 3. Funcionalidades

- Autenticação SSH por chave ED25519.
- Transferência de arquivos via SFTP.
- Gerenciamento remoto de containers Docker.
- Criação automática da rede fullfast-net.
- Persistência dos dados e da identidade SSH.
- Disponibilização de aplicações nas portas 4000 a 4020.
- Healthcheck do servidor de execução.

## 4. Estrutura de arquivos

    infra/execution-server/
    ├── keys/
    ├── .dockerignore
    ├── .gitignore
    ├── Dockerfile
    ├── compose.yaml
    ├── entrypoint.sh
    ├── sshd_config
    └── README.md

O diretório keys deve ser criado localmente.
As chaves SSH não são versionadas no Git.

## 5. Pré-requisitos

- Docker Desktop ou Docker Engine.
- Docker Compose.
- Git.
- Cliente SSH e SFTP.
- Portas 2222 e 4000-4020 disponíveis.

## 6. Configuração do ambiente

Execute os comandos a partir da raiz do repositório.

### 6.1. Gerar as chaves SSH

    mkdir infra/execution-server/keys

    ssh-keygen -t ed25519 -C "fullfast-devops-local" -f infra/execution-server/keys/id_ed25519

No laboratório local, a chave pode ser criada sem passphrase
para permitir a integração automatizada com o backend.

No PowerShell:

    Copy-Item infra/execution-server/keys/id_ed25519.pub infra/execution-server/keys/authorized_keys

No Linux:

    cp infra/execution-server/keys/id_ed25519.pub infra/execution-server/keys/authorized_keys

### 6.2. Construir e iniciar o servidor

    docker compose -f infra/execution-server/compose.yaml up -d --build

### 6.3. Verificar o status

    docker compose -f infra/execution-server/compose.yaml ps

    docker logs --tail 40 fullfast-execution-server

Aguarde o status healthy.

## 7. Parâmetros de integração

| Parâmetro | Valor local |
|---|---|
| VPS_HOST | 127.0.0.1 |
| VPS_PORT | 2222 |
| VPS_USER | terabits |
| VPS_PRIVATE_KEY_PATH | Caminho absoluto da chave privada |
| VPS_APPS_DIR | /opt/terabits/apps |
| VPS_DOCKER_NETWORK | fullfast-net |
| VPS_PUBLIC_URL_BASE | http://localhost |
| PORT_RANGE_START | 4000 |
| PORT_RANGE_END | 4020 |

Esses parâmetros são destinados ao backend executado
diretamente na máquina host.

Quando a API e o servidor de execução são iniciados pelo Compose,
a API conecta ao nome de serviço `execution-server` na porta interna
22. A chave pública SSH confiável é gerada automaticamente em um
volume compartilhado somente para leitura pela API. Essa comunicação
usa a rede Docker e não depende de endereços específicos de Windows,
macOS ou Linux.

## 8. Testes funcionais

### 8.1. Conexão SSH

    ssh -i infra/execution-server/keys/id_ed25519 -p 2222 terabits@127.0.0.1

Na primeira conexão, valide a impressão digital do servidor.

Para consultar a identidade SSH:

    docker exec fullfast-execution-server ssh-keygen -lf /etc/ssh/host-keys/ssh_host_ed25519_key.pub

### 8.2. Docker Engine

Dentro da conexão SSH:

    whoami
    hostname
    docker version
    docker ps
    docker network ls

### 8.3. Deploy de aplicação de teste

    docker run -d --name fullfast-test-app --network fullfast-net -p 4000:80 nginx:alpine

Acesse no navegador:

    http://localhost:4000

Para remover a aplicação de teste:

    docker rm -f fullfast-test-app

### 8.4. Conexão SFTP

    sftp -i infra/execution-server/keys/id_ed25519 -P 2222 terabits@127.0.0.1

Diretório remoto das aplicações:

    /opt/terabits/apps

Utilize um arquivo de teste sem informações sensíveis
para validar a transferência.

## 9. Segurança

- Autenticação SSH por chave pública.
- Login remoto como root desabilitado.
- Autenticação por senha desabilitada.
- API Docker restrita ao socket Unix.
- Portas publicadas apenas no localhost.
- Credenciais excluídas do Git e do contexto de build.
- Diretório das aplicações com permissão 700.
- Identidade SSH persistente.

ATENÇÃO: o Docker-in-Docker utiliza modo privilegiado.
O acesso ao grupo docker concede privilégios elevados.

Esta infraestrutura é destinada exclusivamente ao
desenvolvimento e aos testes locais com aplicações confiáveis.
Não representa uma solução de isolamento multi-tenant
adequada para produção.

## 10. Resultados da validação

| Teste | Resultado |
|---|---|
| Build da imagem Docker | Aprovado |
| Inicialização do servidor | Aprovado |
| Healthcheck | Aprovado |
| Autenticação SSH | Aprovado |
| Transferência SFTP | Aprovado |
| Docker Engine remoto | Aprovado |
| Criação manual da rede | Aprovado |
| Reutilização automática da rede | Aprovado |
| Deploy Nginx | Aprovado |
| Acesso HTTP na porta 4000 | Aprovado |
| Criação automática em ambiente limpo | Pendente |
| Integração automatizada com backend | Validada em ambiente local (resultado reportado) |

## 11. Limitações conhecidas

O Docker Desktop apresentou avisos relacionados a nftables,
fsverity, blkio e cgroup v1, sem impedir os testes realizados.

A integração com o backend Java 25 e Spring Boot 4 foi reportada como validada em ambiente local, utilizando SSHJ para comunicação SSH/SFTP.

## 12. Encerramento do ambiente

    docker compose -f infra/execution-server/compose.yaml down

Não utilize a opção -v caso deseje preservar os dados
e a identidade SSH do servidor.

## 13. Projeto

Projeto Integrador: FullFast
Equipe: TeraFast
Programa: FAP - Aponti Academy
Área: DevOps / Infraestrutura

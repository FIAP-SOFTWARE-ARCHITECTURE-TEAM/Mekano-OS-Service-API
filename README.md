# Mekano OS Service API

[![Quality Gate](https://sonarcloud.io/api/project_badges/measure?project=FIAP-SOFTWARE-ARCHITECTURE-TEAM_Mekano-OS-Service-API&metric=alert_status)](https://sonarcloud.io/summary/overall?id=FIAP-SOFTWARE-ARCHITECTURE-TEAM_Mekano-OS-Service-API) [![Cobertura](https://sonarcloud.io/api/project_badges/measure?project=FIAP-SOFTWARE-ARCHITECTURE-TEAM_Mekano-OS-Service-API&metric=coverage)](https://sonarcloud.io/summary/overall?id=FIAP-SOFTWARE-ARCHITECTURE-TEAM_Mekano-OS-Service-API)

Serviço de **Ordem de Serviço**: abertura, ciclo de status, histórico, escopo de itens e liberação da entrega. É o ponto de encontro da Saga e o repositório que cria a **rede e o cluster EKS** compartilhados (ADR-021).

**Banco: PostgreSQL (relacional, próprio).** A OS depende de transações (estado, histórico e outbox no mesmo commit), integridade entre OS, itens e histórico e consultas com filtros.

Stack: Java 17, Quarkus 3.40, Maven multi-módulo (`os-domain`, `os-application`, `os-infrastructure`, `os-rest`), Flyway.

## Arquitetura do produto

```mermaid
flowchart LR
    U["Cliente e equipe"] -->|login| SLS["Serverless: login JWT"]
    SLS -->|REST interno| REG["Registry<br/>PostgreSQL"]
    U -->|REST com JWT| OS["OS<br/>PostgreSQL"]
    U -->|REST com JWT| BIL["Billing<br/>PostgreSQL"]
    U -->|REST com JWT| EXE["Execution<br/>DynamoDB"]
    U -->|REST com JWT| REG
    U -->|REST com JWT| SUP["Supplies<br/>PostgreSQL"]
    OS -->|"SNS os-events.fifo"| BIL
    OS -->|"SNS os-events.fifo"| EXE
    OS -->|"SNS os-events.fifo"| SUP
    BIL -->|"SQS os-inbound.fifo"| OS
    EXE -->|"SQS os-inbound.fifo"| OS
    SUP -->|"SQS os-inbound.fifo"| OS
    OS -->|REST| REG
    SUP -->|REST| REG
    BIL -->|REST| REG
    BIL -->|REST| OS
    EXE -->|REST| OS
    BIL <-->|"pagamento e webhook"| MP["Mercado Pago"]
    BIL -->|avisos| WA["Evolution API (WhatsApp)"]
    classDef atual fill:#ffd54f,stroke:#e65100,stroke-width:3px,color:#000
    class OS atual
```

## Eventos deste serviço

```mermaid
flowchart LR
    BIL["Billing"] -->|"OrcamentoGerado, OrcamentoAprovado, OrcamentoReprovado, OrcamentoExpirado, PagamentoConfirmado, PagamentoEstornado, CobrancaFalhou"| IN["SQS os-inbound.fifo"]
    EXE["Execution"] -->|ExecucaoFinalizada| IN
    SUP["Supplies"] -->|ReservaPecasRecusada| IN
    IN --> OS["OS"]
    OS -->|"OrdemDeServicoCriada, DiagnosticoFinalizado, OSExecucaoIniciada, OSFinalizada, OSCancelada, OSEntregue, OsTransitioned, ReservaPecasSolicitada, RefazerOrcamentoSolicitado"| T["SNS os-events.fifo"]
```

Formatos e schemas: [docs/events/README.md](docs/events/README.md).

## Saga coreografada

**Escolha:** Saga coreografada por eventos, sem orquestrador central (RN-049, ADR-010).

**Justificativa:** os serviços ficam menos acoplados, não há um orquestrador que seja ponto único de falha e a solução reaproveita o que a OS e a Execução já usavam (outbox transacional e consumidor idempotente por `eventId`). O custo é que o fluxo fica distribuído e precisa ser rastreado pelos eventos, o que é compensado com `X-Correlation-Id` e `traceparent` propagados nas mensagens.

| Passo | Eventos | Se falhar ou for desfeito | Quem compensa |
|---|---|---|---|
| 1. Abertura da OS | `OrdemDeServicoCriada` (OS) | `OSCancelada` | Execution tira a OS da fila |
| 2. Diagnóstico e orçamento | `DiagnosticoFinalizado` (OS), `OrcamentoGerado` (Billing) | `OrcamentoReprovado` ou `OrcamentoExpirado` (72 h) | OS cancela a OS (no adendo, só descarta os itens pendentes) |
| 3. Aprovação e reserva de peças | `OrcamentoAprovado` (Billing), `ReservaPecasSolicitada` (OS) | `ReservaPecasRecusada` (Supplies): peça inexistente ou inativa | OS volta a aguardar aprovação e publica `RefazerOrcamentoSolicitado`; Billing refaz o orçamento; Execution tira a OS da fila |
| 4. Finalização e cobrança | `ExecucaoFinalizada` (Execution), `OSFinalizada` (OS) | `CobrancaFalhou` (Billing) | OS volta ao status anterior; Supplies desfaz a baixa; Execution reabre o reparo |
| 5. Pagamento e entrega | `PagamentoConfirmado` (Billing) | `PagamentoEstornado` | OS bloqueia a entrega |
| Cancelamento da OS | `OSCancelada` (OS) | etapa terminal | Supplies libera e devolve peças; Billing cancela a cobrança ou estorna; Execution encerra |

**O que este serviço compensa:** publica o estado que os demais usam para desfazer o que fizeram. Ela própria volta a `AGUARDANDO_APROVACAO` quando a reserva é recusada, volta ao status anterior quando a cobrança falha, cancela a OS com orçamento reprovado ou expirado e bloqueia a entrega após estorno.

## Executar localmente

Pré-requisitos: Java 17 e Docker.

```bash
cp .env.example .env
make up     # PostgreSQL (5435) e LocalStack com SNS/SQS (4566)
make dev    # http://localhost:8080 (em dev a autorização por perfil fica desligada)
```

A porta 5435 também é o padrão do banco do Billing e a 4566 a do LocalStack da Execution: ajuste as variáveis se rodar os três ao mesmo tempo. Sem SQS ligado (`OS_SQS_CONSUMER_ENABLED`, `OS_OUTBOX_RELAY_ENABLED`, padrão `false`), os eventos ficam no outbox.

## API

Prefixo `/api/v1`. Swagger UI em `http://localhost:8080/q/swagger-ui` e OpenAPI em `/q/openapi`, **habilitados em todos os perfis**.

No cluster, o Ingress só publica a API (não publica `/q`), então use port-forward:

```bash
kubectl -n mekano port-forward svc/mekano-os-service 9080:80
# http://localhost:9080/q/swagger-ui
```

Coleção Postman: [newman/Mekano_OS_Service.postman_collection.json](newman/Mekano_OS_Service.postman_collection.json) (variável `authToken`; o CI usa `scripts/generate-test-jwt.mjs` e `scripts/mock-monolith.py`, veja [ci.yml](.github/workflows/ci.yml)). Contratos: [docs/API_E_EVENTOS.md](docs/API_E_EVENTOS.md).

## Testes e cobertura

```bash
./mvnw -B -ntp verify -pl os-rest -am   # ou: make build
```

Relatório: `os-rest/target/site/jacoco-aggregate/index.html`.

**Evidência medida com JaCoCo em 22/12/2026** (`verify` local com sucesso: 166 testes, 0 falhas, 0 erros, 0 ignorados):

| Escopo | Linhas | Instruções | Ramos |
|---|---|---|---|
| Agregado (domain, application, infrastructure) | **96,7%** (1337/1382) | 97,3% | 85,4% |
| Módulo REST (relatório próprio) | **97,6%** (203/208) | 96,4% | 74,4% |

O agregado exclui DTOs, requests, responses, resources, entities, configs, exception mappers, mappers gerados e repositórios Panache (ver `os-rest/pom.xml`). O CI deste repositório **não tem `jacoco:check`**: a verificação fica a cargo do quality gate do SonarCloud (RN-053).

SonarCloud: [FIAP-SOFTWARE-ARCHITECTURE-TEAM_Mekano-OS-Service-API](https://sonarcloud.io/summary/overall?id=FIAP-SOFTWARE-ARCHITECTURE-TEAM_Mekano-OS-Service-API). O plano Free só analisa a branch principal e os PRs voltados para ela, então os badges refletem essa branch e podem não incluir o que ainda está em PR.

## CI/CD e deploy

- **CI** ([ci.yml](.github/workflows/ci.yml)), em push e PR para `develop` e `main`: build, testes, Newman e SonarCloud.
- **CD** ([cd.yml](.github/workflows/cd.yml)), em push na `main` ou manual: imagem no GHCR, `terraform/app` (SNS, SQS, IRSA) e deploy no EKS `mekano-eks`, namespace `mekano`.
- **Rede e cluster** ([infra-shared.yml](.github/workflows/infra-shared.yml), manual, `network` antes de `cluster`) e **banco** ([infra-database.yml](.github/workflows/infra-database.yml), manual). Detalhes em [terraform/README.md](terraform/README.md). A OS é implantada primeiro: os outros serviços dependem dela.
- Variável `AWS_ROLE_ARN` (OIDC), `AUTH_API_URL` e secret `GHCR_PULL_TOKEN`. A chave pública do JWT e o segredo do serviço `os` vêm do Secrets Manager criado pelo Serverless.

> **Estado do deploy:** os workflows, o Terraform e os manifestos existem no repositório, mas o deploy da fase 4 **ainda não foi executado nem validado na AWS** (22/12/2026).

## Observabilidade

- Métricas Prometheus em `/q/metrics`; os pods têm as anotações `prometheus.io/*`.
- Logs em JSON no perfil `prod`, com `X-Correlation-Id` (recebido ou gerado) e `traceId`.
- Traces OpenTelemetry por OTLP (`OTEL_EXPORTER_OTLP_ENDPOINT`, desligue com `OTEL_SDK_DISABLED=true`); o contexto segue nas mensagens pelo atributo `traceparent`.
- Métricas próprias: `os_eventos_falha_definitiva_total` e `os_eventos_mensagem_invalida_total`.
- Painéis, alertas e a pilha (Prometheus, Grafana, Loki, Tempo, Alloy) ficam em [Mekano-infrastructure-Observability](https://github.com/FIAP-SOFTWARE-ARCHITECTURE-TEAM/Mekano-infrastructure-Observability).

## Documentação

- [Plano do microsserviço](docs/PLANO_MICROSERVICO.md) (histórico)
- [AGENTS.md](AGENTS.md): convenções do repositório

## Repositórios do produto

- [Billing (orçamento e pagamento)](https://github.com/FIAP-SOFTWARE-ARCHITECTURE-TEAM/Mekano-Billing-Service-API)
- [Registry (cadastros)](https://github.com/FIAP-SOFTWARE-ARCHITECTURE-TEAM/Mekano-Registry-Service-API)
- [Supplies (estoque e compras)](https://github.com/FIAP-SOFTWARE-ARCHITECTURE-TEAM/Mekano-Supplies-Purchase-Request-Service-API)
- [Execution (fila e produção)](https://github.com/FIAP-SOFTWARE-ARCHITECTURE-TEAM/Mekano-Execution-Service-API)
- [Serverless (login)](https://github.com/FIAP-SOFTWARE-ARCHITECTURE-TEAM/Mekano-Serverless)
- [Observabilidade](https://github.com/FIAP-SOFTWARE-ARCHITECTURE-TEAM/Mekano-infrastructure-Observability)
- [Documentação do produto](https://github.com/FIAP-SOFTWARE-ARCHITECTURE-TEAM/Mekano-DOCS)

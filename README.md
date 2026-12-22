# Mekano OS Service API

Microserviço de **Ordem de Serviço** do ecossistema Mekano (comunicação síncrona com `Registry`, e assíncrona via SNS/SQS).

- Java 17 · Quarkus 3.40 · Maven multi-módulo · Clean Architecture
- PostgreSQL (RDS exclusivo) · Flyway · Panache · MapStruct
- Mensageria: SNS + SQS (LocalStack em dev)
- Autenticação: JWT EdDSA validado com chave pública

## Módulos

| Módulo | Responsabilidade |
|---|---|
| `os-domain` | Modelos, VOs, eventos, ports (sem framework) |
| `os-application` | Services / casos de uso |
| `os-infrastructure` | JPA, repositórios, outbox, REST clients, mensageria |
| `os-rest` | Resources JAX-RS, DTOs, configuração, entrypoint Quarkus |

## Rodando localmente

```bash
cp .env.example .env
make up      # Postgres (porta 5435) + LocalStack (SNS/SQS)
make dev     # http://localhost:8080
```

- Swagger UI: `http://localhost:8080/q/swagger-ui`
- Health: `http://localhost:8080/q/health`
- API: prefixo `/api/v1`

> Ao rodar múltiplos microserviços localmente na mesma máquina, defina `QUARKUS_HTTP_PORT` (ex.: `8081` para Registry, `8082` para Supplies) para evitar conflito na porta `8080`.

## Testes e build

```bash
make test
make build   # verify + relatório JaCoCo agregado (os-rest/target/site/jacoco-aggregate)
```

## Infraestrutura e Deploy (AWS / EKS)

A infraestrutura e o deploy são separados em stacks independentes integrados à infra compartilhada (VPC e EKS descobertos via `data` sources):

| Diretório | Escopo | Execução |
|---|---|---|
| `terraform/database/` | RDS PostgreSQL 16 exclusivo (`mekano_os`), SG, Subnet Group e Secrets Manager | Manual ou via [infra-database.yml](.github/workflows/infra-database.yml) |
| `terraform/app/` | Tópico SNS FIFO (`os-events.fifo`), filas SQS FIFO (`os-inbound.fifo` / DLQ) e IAM Role (IRSA) | Automático no [cd.yml](.github/workflows/cd.yml) |
| `k8s/` | Manifests Kubernetes com Kustomize (`ServiceAccount`, `ConfigMap`, `Deployment`, `Service`, `HPA`) | Automático no [cd.yml](.github/workflows/cd.yml) |

### Execução manual (opcional)

```bash
# 1. Banco de dados (rodar primeiro)
cd terraform/database
cp backend.hcl.example backend.hcl && cp terraform.tfvars.example terraform.tfvars
terraform init -backend-config=backend.hcl
terraform apply

# 2. Recursos AWS da aplicação (SNS, SQS, IRSA)
cd ../app
cp backend.hcl.example backend.hcl && cp terraform.tfvars.example terraform.tfvars
terraform init -backend-config=backend.hcl
terraform apply

# 3. Deploy no EKS
aws eks update-kubeconfig --name mekano-shared-eks --region us-east-1
kubectl apply -k ../../k8s/overlays/prod
```

### Secrets e Variables no GitHub Actions

- **Secrets:** `AWS_ROLE_ARN` (OIDC), `GHCR_PULL_TOKEN`. A chave pública EdDSA e o segredo do serviço `os` são lidos do Secrets Manager do Mekano-Serverless (`mekano/dev/auth/jwt-public-key` e `mekano/dev/auth/servico/os`)
- **Variables:** `AWS_REGION`, `EKS_CLUSTER_NAME`, `K8S_NAMESPACE`, `TF_STATE_BUCKET`, `TF_STATE_LOCK_TABLE`

## Documentação
- [Plano do microserviço](docs/PLANO_MICROSERVICO.md)
- [AGENTS.md](AGENTS.md) — convenções para contribuidores e agentes

## Saga coreografada (RN-049)

A OS não chama mais o Supplies por REST: o fluxo é por eventos no SNS `os-events.fifo` e na fila `os-inbound.fifo`.

1. `DiagnosticoFinalizado` (OS) → Billing gera o orçamento → `OrcamentoGerado`.
2. `OrcamentoAprovado` (Billing) → OS vai a `AGUARDANDO_EXECUCAO` e publica `ReservaPecasSolicitada` (só peças).
3. Supplies reserva ou responde `ReservaPecasRecusada` → OS volta a `AGUARDANDO_APROVACAO` e publica `RefazerOrcamentoSolicitado` (RN-043).
4. `ExecucaoFinalizada` (Execution) → OS `FINALIZADA` e publica `OSFinalizada`.
5. `PagamentoConfirmado` com `entregaLiberada` libera a entrega; `CobrancaFalhou` devolve a OS ao status anterior (RN-014); `PagamentoEstornado` bloqueia a entrega.

Contratos, formatos e alertas: [docs/events/README.md](docs/events/README.md).

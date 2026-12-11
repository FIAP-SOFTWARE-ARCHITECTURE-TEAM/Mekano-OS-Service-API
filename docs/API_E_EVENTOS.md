# API e Eventos — Mekano OS Service

Documento de referência dos contratos **síncronos (REST)** e **assíncronos (SNS/SQS)** expostos e consumidos pelo `Mekano-OS-Service-API`.

Objetivo: ser a base única para integração dos demais microsserviços (**Orçamento**, **Pagamento**, **Auditoria**, **WhatsApp**, **Estoque/Supplies**, **Registry**) com o contexto de Ordem de Serviço.

> Fonte: código-fonte do repositório (`os-rest`, `os-application`, `os-domain`, `os-infrastructure`), `docs/events/`, `terraform/app` e `k8s/base`. Em caso de divergência, o código prevalece.

| Item | Valor |
|---|---|
| Serviço | `mekano-os-service` |
| Versão da API | `1.0.0` (OpenAPI) |
| Prefixo REST | `/api/v1` |
| Porta padrão | `8080` |
| Content-Type | `application/json` |
| Erros | `application/problem+json` (RFC 7807) |
| Autenticação | JWT EdDSA, issuer `mekano-api` (somente validação, não emite tokens) |
| Tópico de saída | SNS FIFO `os-events.fifo` |
| Fila de entrada | SQS FIFO `os-inbound.fifo` + DLQ `os-inbound-dlq.fifo` |

## Sumário

1. [Visão geral](#1-visão-geral)
2. [Modelo de domínio](#2-modelo-de-domínio)
3. [Catálogo REST](#3-catálogo-rest)
4. [DTOs](#4-dtos)
5. [Eventos publicados (SNS FIFO)](#5-eventos-publicados-sns-fifo)
6. [Eventos consumidos (SQS FIFO)](#6-eventos-consumidos-sqs-fifo)
7. [Integrações síncronas de saída](#7-integrações-síncronas-de-saída)
8. [Schema do banco](#8-schema-do-banco)
9. [Configuração](#9-configuração)
10. [Checklist de integração e observações](#10-checklist-de-integração-e-observações)

---

## 1. Visão geral

### 1.1 Convenções

| Tema | Regra |
|---|---|
| Identificadores | `uuid` (UUID v4) — a PK numérica (`Long`) não é exposta |
| Datas/horas | `LocalDateTime` ISO-8601 **sem offset**, no fuso `America/Sao_Paulo` (ex.: `2026-12-10T14:02:11`) |
| Valores monetários | `number` com 2 casas (`BigDecimal`) |
| Paginação | `page` (0-based, default `0`), `size` (default `10`), `sort` (default `createdAt,desc`) |
| Ordenação | Campos aceitos: `createdAt`, `status`, `descricaoProblema`; campo inválido cai para `createdAt` |
| Erros | `application/problem+json` com `type`, `title`, `status`, `detail`, `instance` |
| Idempotência (eventos) | Chave `eventId` (UUID gerado na origem) |
| Garantia de entrega | *At-least-once* — consumidores **devem** ser idempotentes |

### 1.2 Autenticação

- Tokens são emitidos pelo **Mekano-API / Lambda Auth** e validados aqui com chave pública (`publicKey.pem`, algoritmo `EdDSA`, issuer `mekano-api`).
- Roles usadas: `admin`, `atendente`, `mecanico`.
- `%dev`: segurança desabilitada (`quarkus.security.auth.enabled-in-dev-mode=false`).
- O header `Authorization` da requisição de entrada é **propagado** às chamadas REST de saída (Registry/Supplies) via `AuthorizationHeaderFactory`.

### 1.3 Autorização real dos endpoints

> ⚠️ Alguns endpoints têm `@RolesAllowed` **comentado no código** e, portanto, estão abertos hoje. A coluna “Roles no código” reflete exatamente o que está ativo.

| Endpoint | Roles no código |
|---|---|
| `POST /api/v1/os` | sem restrição (`@RolesAllowed` comentado) |
| `GET /api/v1/os` | sem restrição (`@RolesAllowed` comentado) |
| `GET /api/v1/os/filtro` | sem restrição (`@RolesAllowed` comentado) |
| `GET /api/v1/os/tempo-medio` | sem restrição (`@RolesAllowed` comentado) |
| `GET /api/v1/os/{id}/status` | `@PermitAll` (público) |
| `GET /api/v1/os/{id}` | `admin`, `atendente`, `mecanico` |
| `PUT /api/v1/os/{id}` | `admin`, `atendente` |
| `PUT /api/v1/os/{id}/iniciar-diagnostico` | `mecanico`, `admin` |
| `PUT /api/v1/os/{id}/finalizar-diagnostico` | `mecanico`, `admin` |
| `PUT /api/v1/os/{id}/iniciar-execucao` | `mecanico`, `admin` |
| `PUT /api/v1/os/{id}/finalizar-execucao` | `mecanico`, `admin` |
| `PUT /api/v1/os/{id}/cancelar` | `admin`, `atendente` |
| `PATCH /api/v1/os/{id}/entregar` | `admin`, `atendente` |

### 1.4 Endpoints de plataforma

| Endpoint | Descrição |
|---|---|
| `GET /q/health` | Health check agregado (SmallRye Health) |
| `GET /q/health/live` | Liveness probe |
| `GET /q/swagger-ui` | Swagger UI (sempre habilitado) |
| `GET /q/openapi` | Documento OpenAPI 3 |

---

## 2. Modelo de domínio

### 2.1 Enums

**`StatusOS`** — ciclo de vida da Ordem de Serviço.

| Valor | Descrição |
|---|---|
| `RECEBIDA` | OS criada, aguardando início do diagnóstico |
| `EM_DIAGNOSTICO` | Diagnóstico técnico em andamento |
| `AGUARDANDO_APROVACAO` | Diagnóstico concluído; evento enviado ao Orçamento |
| `AGUARDANDO_EXECUCAO` | Orçamento aprovado (evento do Orçamento); peças reservadas |
| `EM_EXECUCAO` | Execução iniciada por um mecânico |
| `FINALIZADA` | Execução concluída; evento enviado ao Pagamento |
| `ENTREGUE` | Veículo entregue ao cliente (terminal) |
| `CANCELADA` | OS cancelada manualmente ou por orçamento (terminal) |

Transições permitidas:

```text
RECEBIDA ──────────────► EM_DIAGNOSTICO ──────► AGUARDANDO_APROVACAO ──────► AGUARDANDO_EXECUCAO ──────► EM_EXECUCAO ──────► FINALIZADA ──────► ENTREGUE
    │                          │                          │                            │                       │
    └──────────────┴──────────┴──────────────────────────┴───────────────────────┴──────────► CANCELADA
```

- `ENTREGUE` e `CANCELADA` são terminais (não há reabertura).
- Cancelamento é bloqueado em `EM_EXECUCAO`.

**`StatusEntrega`** — situação da entrega do veículo.

| Valor | Descrição |
|---|---|
| `NAO_LIBERADA` | Pagamento ainda não confirmado |
| `LIBERADA_PARA_ENTREGA` | Pagamento confirmado (evento do Pagamento) ou OS cancelada |
| `ENTREGUE` | Veículo retirado (terminal) |

Transições: `NAO_LIBERADA → LIBERADA_PARA_ENTREGA → ENTREGUE`.

**`TipoItemOs`** — tipo do item da OS.

| Valor | Origem no catálogo |
|---|---|
| `PECA` | `GET /api/v4/pecas/{uuid}` (Registry) |
| `SERVICO` | `GET /api/v4/servicos/{uuid}` (Registry) |

### 2.2 Regras de negócio relevantes para integradores

| Regra | Impacto |
|---|---|
| Itens guardam **snapshot** (descrição + valor unitário) no momento da inclusão | Mudanças posteriores no catálogo não alteram OS existentes |
| Criação/atualização valida cliente e veículo no Registry | Cliente/veículo inativo ou veículo de outro cliente → `404` |
| Itens só podem ser incluídos/alterados em `RECEBIDA` e `EM_DIAGNOSTICO` | Fora desses estados → `422` |
| `finalizar-diagnostico` exige ao menos 1 item | Sem itens → `422` |
| Cancelamento libera a entrega (`statusEntrega → LIBERADA_PARA_ENTREGA`) | Permite retirada do veículo mesmo sem pagamento |
| Cancelamento em `EM_EXECUCAO` é proibido | → `422` |
| Entrega exige `statusEntrega = LIBERADA_PARA_ENTREGA` | Sem pagamento confirmado → `422` |
| OS `CANCELADA` pode ser “entregue”: apenas `statusEntrega` muda | `StatusOS` permanece `CANCELADA` |
| Aprovação de orçamento reserva peças no Supplies | Falha de estoque → `409` e rollback |
| Finalização de execução consome peças no Supplies | Falha de estoque → `409` e rollback |

---

## 3. Catálogo REST

### 3.1 Resumo dos endpoints

Base URL: `http://<host>:8080/api/v1`

| # | Método | Path | Autorização | Descrição | Status de sucesso |
|---|---|---|---|---|---|
| 1 | `POST` | `/os` | aberto* | Cria OS em `RECEBIDA` | `201` + `Location` |
| 2 | `GET` | `/os` | aberto* | Lista paginada | `200` |
| 3 | `GET` | `/os/filtro` | aberto* | Lista com filtros e prioridade de status | `200` |
| 4 | `GET` | `/os/tempo-medio` | aberto* | Tempo médio de execução | `200` |
| 5 | `GET` | `/os/{id}/status` | público | Status resumido | `200` |
| 6 | `GET` | `/os/{id}` | admin, atendente, mecanico | Detalhe da OS | `200` |
| 7 | `PUT` | `/os/{id}` | admin, atendente | Atualiza dados (só `RECEBIDA`) | `200` |
| 8 | `PUT` | `/os/{id}/iniciar-diagnostico` | mecanico, admin | `RECEBIDA → EM_DIAGNOSTICO` | `200` |
| 9 | `PUT` | `/os/{id}/finalizar-diagnostico` | mecanico, admin | `EM_DIAGNOSTICO → AGUARDANDO_APROVACAO` | `200` |
| 10 | `PUT` | `/os/{id}/iniciar-execucao` | mecanico, admin | `AGUARDANDO_EXECUCAO → EM_EXECUCAO` | `200` |
| 11 | `PUT` | `/os/{id}/finalizar-execucao` | mecanico, admin | `EM_EXECUCAO → FINALIZADA` | `200` |
| 12 | `PUT` | `/os/{id}/cancelar` | admin, atendente | Cancela a OS | `200` |
| 13 | `PATCH` | `/os/{id}/entregar` | admin, atendente | Registra entrega do veículo | `200` |

\* `@RolesAllowed` comentado no código (ver [1.3](#13-autorização-real-dos-endpoints)).

Todas as respostas de erro seguem o formato:

```json
{
  "type": "about:blank",
  "title": "Not Found",
  "status": 404,
  "detail": "Ordem de serviço não encontrada: 40142774-ba9a-4088-8955-2b1b104cea4d",
  "instance": "api/v1/os/40142774-ba9a-4088-8955-2b1b104cea4d"
}
```

---

### 3.2 `POST /api/v1/os` — Criar OS

Cria uma OS com status `RECEBIDA` e `statusEntrega = NAO_LIBERADA`. Valida cliente e veículo no Registry, resolve os itens no catálogo (snapshot) e publica os eventos de criação.

- **Autorização:** sem restrição no código atual (`@RolesAllowed` comentado).
- **Request body:** [`CreateOrdemDeServicoRequest`](#41-requests)
- **Resposta:** `201 Created`, header `Location: <base>/api/v1/os/{uuid}`, corpo [`OrdemDeServicoResponse`](#42-responses)

Tabela de campos do request:

| Campo | Tipo | Obrigatório | Validação | Descrição |
|---|---|---|---|---|
| `clienteUuid` | `uuid` | sim | `@NotNull` | Cliente (validado no Registry) |
| `veiculoUuid` | `uuid` | sim | `@NotNull` | Veículo (deve pertencer ao cliente) |
| `descricaoProblema` | `string` | sim | `@NotBlank` | Problema relatado; máx. 500 no banco |
| `itens[]` | array | não | `@Valid` | Itens iniciais (snapshot do catálogo) |
| `itens[].referenciaUuid` | `uuid` | sim | `@NotNull` | UUID da peça/serviço no catálogo |
| `itens[].tipo` | `PECA \| SERVICO` | sim | `@NotNull` | Define o catálogo consultado |
| `itens[].quantidade` | `integer` | não | `@Positive` | Default `1` quando ausente |

Exemplo de request:

```json
{
  "clienteUuid": "8d4c2b10-0000-4000-8000-000000000001",
  "veiculoUuid": "7b2a1f30-0000-4000-8000-000000000002",
  "descricaoProblema": "Barulho no freio dianteiro ao frear",
  "itens": [
    {
      "referenciaUuid": "9a1b2c3d-0000-4000-8000-000000000002",
      "tipo": "PECA",
      "quantidade": 2
    }
  ]
}
```

Exemplo de resposta `201`:

```json
{
  "id": "40142774-ba9a-4088-8955-2b1b104cea4d",
  "clienteUuid": "8d4c2b10-0000-4000-8000-000000000001",
  "veiculoUuid": "7b2a1f30-0000-4000-8000-000000000002",
  "descricaoProblema": "Barulho no freio dianteiro ao frear",
  "status": "RECEBIDA",
  "statusEntrega": "NAO_LIBERADA",
  "motivoCancelamento": null,
  "orcamentoUuid": null,
  "dataAprovacao": null,
  "mecanicoUuid": null,
  "execucaoIniciadaEm": null,
  "execucaoFinalizadaEm": null,
  "observacaoExecucao": null,
  "entregueEm": null,
  "recebidoPor": null,
  "createdAt": "2026-12-10T14:02:11",
  "valorTotalItens": 240.00,
  "itens": [
    {
      "id": "c1e2d3f4-0000-4000-8000-000000000010",
      "referenciaUuid": "9a1b2c3d-0000-4000-8000-000000000002",
      "tipo": "PECA",
      "descricao": "Pastilha de freio dianteira",
      "valorUnitario": 120.00,
      "quantidade": 2,
      "valorTotal": 240.00
    }
  ]
}
```

Códigos de retorno:

| Status | Situação |
|---|---|
| `201` | OS criada |
| `400` | Campos obrigatórios ausentes/inválidos |
| `404` | Cliente inativo, veículo inexistente/de outro cliente ou item não encontrado/inativo no catálogo |
| `500` | Erro interno |

Efeitos assíncronos (Outbox → SNS):

- `OrdemDeServicoCriada`
- `OsTransitioned` (`statusAnterior = null`, `statusNovo = RECEBIDA`, `observacao = "OS criada"`)

---

### 3.3 `GET /api/v1/os` — Listar OS (paginado)

Lista OS ativas (`isActive = true`) com paginação e ordenação configurável.

| Query param | Tipo | Default | Descrição |
|---|---|---|---|
| `page` | `integer` | `0` | Página (0-based) |
| `size` | `integer` | `10` | Tamanho da página |
| `sort` | `string` | `createdAt,desc` | `campo,direção` (`asc`/`desc`); campos: `createdAt`, `status`, `descricaoProblema` |

Exemplo: `GET /api/v1/os?page=0&size=10&sort=createdAt,desc`

Resposta `200` — [`OrdemDeServicoPageResponse`](#42-responses):

```json
{
  "content": [
    {
      "id": "40142774-ba9a-4088-8955-2b1b104cea4d",
      "clienteUuid": "8d4c2b10-0000-4000-8000-000000000001",
      "veiculoUuid": "7b2a1f30-0000-4000-8000-000000000002",
      "descricaoProblema": "Barulho no freio dianteiro ao frear",
      "status": "AGUARDANDO_EXECUCAO",
      "statusEntrega": "NAO_LIBERADA",
      "motivoCancelamento": null,
      "orcamentoUuid": "b2c3d4e5-0000-4000-8000-000000000020",
      "dataAprovacao": "2026-12-11T09:15:00",
      "mecanicoUuid": null,
      "execucaoIniciadaEm": null,
      "execucaoFinalizadaEm": null,
      "observacaoExecucao": null,
      "entregueEm": null,
      "recebidoPor": null,
      "createdAt": "2026-12-10T14:02:11",
      "valorTotalItens": 240.00,
      "itens": []
    }
  ],
  "page": 0,
  "size": 10,
  "totalElements": 42,
  "totalPages": 5
}
```

> O `totalElements` é obtido por um `count` separado (`countAll`); não há filtros nesta rota.

---

### 3.4 `GET /api/v1/os/filtro` — Listar com filtros

Lista OS ativas aplicando filtros opcionais. A ordenação é fixa por **prioridade de status** e, dentro do mesmo status, por `createdAt ASC`.

| Query param | Tipo | Obrigatório | Descrição |
|---|---|---|---|
| `status` | `StatusOS` | não | Filtra por status exato |
| `clienteId` | `uuid` | não | Filtra por `clienteUuid` |
| `veiculoId` | `uuid` | não | Filtra por `veiculoUuid` |
| `dataInicio` | `date` (`yyyy-MM-dd`) | não | `createdAt >= dataInicio 00:00:00` |
| `dataFim` | `date` (`yyyy-MM-dd`) | não | `createdAt <= dataFim 23:59:59.999999999` |
| `page` | `integer` | não (default `0`) | Página |
| `size` | `integer` | não (default `10`) | Tamanho |

Prioridade de status (menor = primeiro):

| Ordem | Status |
|---|---|
| 0 | `EM_EXECUCAO` |
| 1 | `AGUARDANDO_APROVACAO` |
| 2 | `EM_DIAGNOSTICO` |
| 3 | `RECEBIDA` |
| 4 | `AGUARDANDO_EXECUCAO` |
| 5 | `FINALIZADA`, `ENTREGUE`, `CANCELADA` (demais) |

Exemplo: `GET /api/v1/os/filtro?status=EM_EXECUCAO&dataInicio=2026-12-01&dataFim=2026-12-31&page=0&size=20`

Resposta `200`: **array simples** de [`OrdemDeServicoResponse`](#42-responses) (sem metadados de paginação).

```json
[
  {
    "id": "40142774-ba9a-4088-8955-2b1b104cea4d",
    "clienteUuid": "8d4c2b10-0000-4000-8000-000000000001",
    "veiculoUuid": "7b2a1f30-0000-4000-8000-000000000002",
    "descricaoProblema": "Barulho no freio dianteiro ao frear",
    "status": "EM_EXECUCAO",
    "statusEntrega": "NAO_LIBERADA",
    "motivoCancelamento": null,
    "orcamentoUuid": "b2c3d4e5-0000-4000-8000-000000000020",
    "dataAprovacao": "2026-12-11T09:15:00",
    "mecanicoUuid": "6f5e4d3c-0000-4000-8000-000000000030",
    "execucaoIniciadaEm": "2026-12-11T10:00:00",
    "execucaoFinalizadaEm": null,
    "observacaoExecucao": "Início do serviço",
    "entregueEm": null,
    "recebidoPor": null,
    "createdAt": "2026-12-10T14:02:11",
    "valorTotalItens": 240.00,
    "itens": []
  }
]
```

> ⚠️ `page`/`size` apenas recortam a lista; o retorno não informa total nem totalPages. Se precisar de metadados, use `GET /os`.

---

### 3.5 `GET /api/v1/os/tempo-medio` — Tempo médio de execução

Calcula o tempo médio (em **minutos**) entre `execucaoIniciadaEm` e `execucaoFinalizadaEm` das OS finalizadas no período, com breakdown por mecânico.

| Query param | Tipo | Obrigatório | Descrição |
|---|---|---|---|
| `dataInicio` | `date` (`yyyy-MM-dd`) | não | Filtra `execucaoFinalizadaEm >= dataInicio 00:00` |
| `dataFim` | `date` (`yyyy-MM-dd`) | não | Filtra `execucaoFinalizadaEm <= dataFim 23:59:59.999999999` |

Resposta `200` — [`TempoMedioResponse`](#42-responses):

```json
{
  "tempoMedioMinutos": 137.5,
  "porMecanico": {
    "6f5e4d3c-0000-4000-8000-000000000030": 120.0,
    "5a4b3c2d-0000-4000-8000-000000000031": 155.0
  }
}
```

- `tempoMedioMinutos` é `null` quando não há OS finalizadas no período.
- `porMecanico` é um mapa `UUID → minutos`; as chaves são serializadas como strings.

---

### 3.6 `GET /api/v1/os/{id}/status` — Status público

Consulta pública e resumida do status da OS (pensada para portal/app do cliente).

- **Autorização:** `@PermitAll`

| Path param | Tipo | Descrição |
|---|---|---|
| `id` | `uuid` | UUID da OS |

Resposta `200` — [`OrdemDeServicoStatusResponse`](#42-responses):

```json
{
  "id": "40142774-ba9a-4088-8955-2b1b104cea4d",
  "status": "FINALIZADA",
  "statusEntrega": "LIBERADA_PARA_ENTREGA",
  "dataEntrada": "2026-12-10T14:02:11"
}
```

Erros: `404` quando a OS não existe ou está inativa.

> `dataEntrada` corresponde ao `createdAt` da OS.

---

### 3.7 `GET /api/v1/os/{id}` — Buscar OS por ID

Retorna a OS completa (com itens).

| Path param | Tipo | Descrição |
|---|---|---|
| `id` | `uuid` | UUID da OS |

Resposta `200` — [`OrdemDeServicoResponse`](#42-responses):

```json
{
  "id": "40142774-ba9a-4088-8955-2b1b104cea4d",
  "clienteUuid": "8d4c2b10-0000-4000-8000-000000000001",
  "veiculoUuid": "7b2a1f30-0000-4000-8000-000000000002",
  "descricaoProblema": "Barulho no freio dianteiro ao frear",
  "status": "EM_EXECUCAO",
  "statusEntrega": "NAO_LIBERADA",
  "motivoCancelamento": null,
  "orcamentoUuid": "b2c3d4e5-0000-4000-8000-000000000020",
  "dataAprovacao": "2026-12-11T09:15:00",
  "mecanicoUuid": "6f5e4d3c-0000-4000-8000-000000000030",
  "execucaoIniciadaEm": "2026-12-11T10:00:00",
  "execucaoFinalizadaEm": null,
  "observacaoExecucao": "Início do serviço",
  "entregueEm": null,
  "recebidoPor": null,
  "createdAt": "2026-12-10T14:02:11",
  "valorTotalItens": 240.00,
  "itens": [
    {
      "id": "c1e2d3f4-0000-4000-8000-000000000010",
      "referenciaUuid": "9a1b2c3d-0000-4000-8000-000000000002",
      "tipo": "PECA",
      "descricao": "Pastilha de freio dianteira",
      "valorUnitario": 120.00,
      "quantidade": 2,
      "valorTotal": 240.00
    },
    {
      "id": "d2e3f4a5-0000-4000-8000-000000000011",
      "referenciaUuid": "1a2b3c4d-0000-4000-8000-000000000003",
      "tipo": "SERVICO",
      "descricao": "Alinhamento de rodas",
      "valorUnitario": 80.00,
      "quantidade": 1,
      "valorTotal": 80.00
    }
  ]
}
```

Erros: `404` (não encontrada/inativa), `401`/`403` (sem token ou role).

> `valorTotalItens` é a soma de `valorTotal` dos itens (não inclui desconto/impostos).

---

### 3.8 `PUT /api/v1/os/{id}` — Atualizar OS

Atualiza cliente, veículo, descrição do problema e **substitui** a lista de itens. Permitido **apenas em `RECEBIDA`**.

- **Autorização:** `admin`, `atendente`
- **Request body:** [`CreateOrdemDeServicoRequest`](#41-requests) (mesmo formato do `POST`)

| Path param | Tipo | Descrição |
|---|---|---|
| `id` | `uuid` | UUID da OS |

Exemplo de request:

```json
{
  "clienteUuid": "8d4c2b10-0000-4000-8000-000000000001",
  "veiculoUuid": "7b2a1f30-0000-4000-8000-000000000002",
  "descricaoProblema": "Barulho no freio dianteiro ao frear em baixa velocidade",
  "itens": [
    {
      "referenciaUuid": "9a1b2c3d-0000-4000-8000-000000000002",
      "tipo": "PECA",
      "quantidade": 4
    }
  ]
}
```

Resposta `200`: [`OrdemDeServicoResponse`](#42-responses) atualizado.

Erros:

| Status | Situação |
|---|---|
| `400` | Dados inválidos |
| `404` | OS, cliente, veículo ou item não encontrado |
| `422` | OS fora de `RECEBIDA` (transição inválida) |

> Este endpoint **não publica eventos de domínio**.

---

### 3.9 `PUT /api/v1/os/{id}/iniciar-diagnostico` — Iniciar diagnóstico

Transição `RECEBIDA → EM_DIAGNOSTICO`.

- **Autorização:** `mecanico`, `admin`
- **Request body:** nenhum

| Path param | Tipo | Descrição |
|---|---|---|
| `id` | `uuid` | UUID da OS |

Resposta `200`: [`OrdemDeServicoResponse`](#42-responses) com `status = EM_DIAGNOSTICO`.

Erros: `404` (OS inexistente), `422` (transição inválida).

Eventos publicados: `OsTransitioned` com `observacao = "Diagnóstico iniciado"`.

---

### 3.10 `PUT /api/v1/os/{id}/finalizar-diagnostico` — Finalizar diagnóstico

Inclui itens adicionais (opcional), exige ao menos um item na OS e transiciona `EM_DIAGNOSTICO → AGUARDANDO_APROVACAO`. Publica o evento que o **Orçamento** consome.

- **Autorização:** `mecanico`, `admin`
- **Request body:** [`FinalizarDiagnosticoRequest`](#41-requests)

| Campo | Tipo | Obrigatório | Validação | Descrição |
|---|---|---|---|---|
| `descricao` | `string` | sim | `@NotBlank` | Resumo do diagnóstico |
| `itens[]` | array | não | `@Valid` | Novos itens identificados no diagnóstico |
| `itens[].referenciaUuid` | `uuid` | sim | `@NotNull` | Peça/serviço no catálogo |
| `itens[].tipo` | `PECA \| SERVICO` | sim | `@NotNull` | — |
| `itens[].quantidade` | `integer` | não | `@Positive` | Default `1` |

Exemplo:

```json
{
  "descricao": "Necessária troca de pastilhas e disco dianteiro",
  "itens": [
    {
      "referenciaUuid": "9a1b2c3d-0000-4000-8000-000000000002",
      "tipo": "PECA",
      "quantidade": 2
    }
  ]
}
```

Resposta `200`: [`OrdemDeServicoResponse`](#42-responses) com `status = AGUARDANDO_APROVACAO`.

Erros: `400`, `404` (OS/item), `422` (transição inválida ou OS sem itens).

Efeitos assíncronos:

- `DiagnosticoFinalizado` (snapshot dos itens + `valorTotal`)
- `OsTransitioned` (`observacao = descricao`)

> ⚠️ A `descricao` do diagnóstico **não é persistida** na OS: ela é usada no evento `DiagnosticoFinalizado` e na observação do `OsTransitioned`.

---

### 3.11 `PUT /api/v1/os/{id}/iniciar-execucao` — Iniciar execução

Transição `AGUARDANDO_EXECUCAO → EM_EXECUCAO`, registrando mecânico e observação inicial.

- **Autorização:** `mecanico`, `admin`
- **Request body:** [`IniciarExecucaoRequest`](#41-requests)

| Campo | Tipo | Obrigatório | Validação | Descrição |
|---|---|---|---|---|
| `mecanicoUuid` | `uuid` | sim | `@NotNull` | Mecânico responsável |
| `observacao` | `string` | não | — | Observação inicial |

Exemplo:

```json
{
  "mecanicoUuid": "6f5e4d3c-0000-4000-8000-000000000030",
  "observacao": "Início do serviço"
}
```

Resposta `200`: [`OrdemDeServicoResponse`](#42-responses) com `status = EM_EXECUCAO`, `mecanicoUuid` e `execucaoIniciadaEm` preenchidos.

Erros: `400` (mecânico ausente), `404`, `422` (transição inválida — a OS precisa estar `AGUARDANDO_EXECUCAO`).

Eventos: `OSExecucaoIniciada`, `OsTransitioned`.

---

### 3.12 `PUT /api/v1/os/{id}/finalizar-execucao` — Finalizar execução

Transição `EM_EXECUCAO → FINALIZADA`. Antes de persistir, **consome as peças** no Supplies (`CONSUMO`).

- **Autorização:** `mecanico`, `admin`
- **Request body:** [`FinalizarExecucaoRequest`](#41-requests) (**opcional** — pode ser enviado vazio/ausente)

| Campo | Tipo | Obrigatório | Descrição |
|---|---|---|---|
| `observacao` | `string` | não | Observação técnica final; se informada, substitui a anterior |

Exemplo:

```json
{
  "observacao": "Serviço concluído, freio testado"
}
```

Resposta `200`: [`OrdemDeServicoResponse`](#42-responses) com `status = FINALIZADA` e `execucaoFinalizadaEm`.

Erros:

| Status | Situação |
|---|---|
| `404` | OS inexistente |
| `409` | Estoque insuficiente (Supplies retornou `409`) — a transação é revertida |
| `422` | Transição inválida (OS não está `EM_EXECUCAO`) |

Eventos: `OSFinalizada`, `OsTransitioned`.

---

### 3.13 `PUT /api/v1/os/{id}/cancelar` — Cancelar OS

Cancela a OS (qualquer status não terminal, exceto `EM_EXECUCAO`). Se a OS estava em `AGUARDANDO_EXECUCAO` (peças reservadas), libera a reserva no Supplies (`LIBERACAO`). Também libera a entrega do veículo.

- **Autorização:** `admin`, `atendente`
- **Request body:** [`MotivoRequest`](#41-requests)

| Campo | Tipo | Obrigatório | Validação | Descrição |
|---|---|---|---|---|
| `motivo` | `string` | sim | `@NotBlank` | Motivo do cancelamento (máx. 500 no banco) |

Exemplo:

```json
{
  "motivo": "Cliente desistiu do serviço"
}
```

Resposta `200`: [`OrdemDeServicoResponse`](#42-responses) com `status = CANCELADA`, `motivoCancelamento` e `statusEntrega = LIBERADA_PARA_ENTREGA` (quando aplicável).

Erros: `400` (motivo ausente), `404`, `422` (OS em `EM_EXECUCAO` ou já terminal).

Eventos: `OSCancelada`, `OsTransitioned`.

---

### 3.14 `PATCH /api/v1/os/{id}/entregar` — Registrar entrega

Registra a retirada do veículo. Exige `statusEntrega = LIBERADA_PARA_ENTREGA` (pagamento confirmado ou OS cancelada).

- **Autorização:** `admin`, `atendente`
- **Request body:** [`RecebidoPorRequest`](#41-requests)

| Campo | Tipo | Obrigatório | Validação | Descrição |
|---|---|---|---|---|
| `recebidoPor` | `string` | sim | `@NotBlank` | Nome de quem retirou o veículo (máx. 200 no banco) |

Exemplo:

```json
{
  "recebidoPor": "João da Silva"
}
```

Resposta `200`: [`OrdemDeServicoResponse`](#42-responses).

Comportamento:

| Status da OS | Efeito |
|---|---|
| `FINALIZADA` + entrega liberada | `status → ENTREGUE`, `statusEntrega → ENTREGUE`, grava `entregueEm` e `recebidoPor` |
| `CANCELADA` + entrega liberada | apenas `statusEntrega → ENTREGUE` (OS continua `CANCELADA`) |

Erros: `400` (nome ausente), `404`, `422` (entrega não liberada ou status incompatível).

Eventos: `OSEntregue`; se o `StatusOS` mudou, também `OsTransitioned` (`observacao = "Entregue a <recebidoPor>"`).

---

## 4. DTOs

### 4.1 Requests

#### `CreateOrdemDeServicoRequest`

| Campo | Tipo | Obrigatório | Validação | Observações |
|---|---|---|---|---|
| `clienteUuid` | `UUID` | sim | `@NotNull` | Validado no Registry |
| `veiculoUuid` | `UUID` | sim | `@NotNull` | Deve pertencer ao cliente |
| `descricaoProblema` | `String` | sim | `@NotBlank` | `VARCHAR(500)` |
| `itens` | `List<CreateItemOsRequest>` | não | `@Valid` | Itens iniciais |

#### `CreateItemOsRequest`

| Campo | Tipo | Obrigatório | Validação | Observações |
|---|---|---|---|---|
| `referenciaUuid` | `UUID` | sim | `@NotNull` | Peça ou serviço no catálogo |
| `tipo` | `TipoItemOs` | sim | `@NotNull` | `PECA` ou `SERVICO` |
| `quantidade` | `Long` | não | `@Positive` | Default `1` |

#### `FinalizarDiagnosticoRequest`

| Campo | Tipo | Obrigatório | Validação | Observações |
|---|---|---|---|---|
| `descricao` | `String` | sim | `@NotBlank` | Não persistida na OS |
| `itens` | `List<CreateItemOsRequest>` | não | `@Valid` | Itens adicionais |

#### `IniciarExecucaoRequest`

| Campo | Tipo | Obrigatório | Validação |
|---|---|---|---|
| `mecanicoUuid` | `UUID` | sim | `@NotNull` |
| `observacao` | `String` | não | — |

#### `FinalizarExecucaoRequest`

| Campo | Tipo | Obrigatório | Validação |
|---|---|---|---|
| `observacao` | `String` | não | — |

> O body inteiro é opcional neste endpoint (o resource aceita request nulo).

#### `MotivoRequest`

| Campo | Tipo | Obrigatório | Validação |
|---|---|---|---|
| `motivo` | `String` | sim | `@NotBlank` |

#### `RecebidoPorRequest`

| Campo | Tipo | Obrigatório | Validação |
|---|---|---|---|
| `recebidoPor` | `String` | sim | `@NotBlank` |

### 4.2 Responses

#### `OrdemDeServicoResponse`

| Campo | Tipo | Nulo? | Descrição |
|---|---|---|---|
| `id` | `UUID` | não | UUID da OS |
| `clienteUuid` | `UUID` | não | Referência ao cliente (sem FK) |
| `veiculoUuid` | `UUID` | não | Referência ao veículo (sem FK) |
| `descricaoProblema` | `String` | não | Problema relatado |
| `status` | `String` | não | Nome de `StatusOS` |
| `statusEntrega` | `String` | não | Nome de `StatusEntrega` |
| `motivoCancelamento` | `String` | sim | Preenchido quando `CANCELADA` |
| `orcamentoUuid` | `UUID` | sim | Preenchido na aprovação do orçamento |
| `dataAprovacao` | `LocalDateTime` | sim | Momento da aprovação |
| `mecanicoUuid` | `UUID` | sim | Preenchido em `EM_EXECUCAO` |
| `execucaoIniciadaEm` | `LocalDateTime` | sim | Início da execução |
| `execucaoFinalizadaEm` | `LocalDateTime` | sim | Fim da execução |
| `observacaoExecucao` | `String` | sim | Observação inicial/final |
| `entregueEm` | `LocalDateTime` | sim | Momento da entrega |
| `recebidoPor` | `String` | sim | Nome de quem retirou |
| `createdAt` | `LocalDateTime` | não | Data de entrada da OS |
| `valorTotalItens` | `BigDecimal` | não | Soma dos itens |
| `itens` | `List<ItemOsResponse>` | não | Itens (snapshot) |

#### `ItemOsResponse`

| Campo | Tipo | Descrição |
|---|---|---|
| `id` | `UUID` | UUID do item na OS |
| `referenciaUuid` | `UUID` | UUID da peça/serviço no catálogo |
| `tipo` | `String` | `PECA` ou `SERVICO` |
| `descricao` | `String` | Snapshot da descrição |
| `valorUnitario` | `BigDecimal` | Snapshot do valor unitário |
| `quantidade` | `Long` | Quantidade |
| `valorTotal` | `BigDecimal` | `valorUnitario × quantidade` |

#### `OrdemDeServicoPageResponse`

| Campo | Tipo | Descrição |
|---|---|---|
| `content` | `List<OrdemDeServicoResponse>` | Itens da página |
| `page` | `int` | Página atual (0-based) |
| `size` | `int` | Tamanho solicitado |
| `totalElements` | `long` | Total de OS ativas |
| `totalPages` | `int` | `ceil(totalElements / size)` |

#### `OrdemDeServicoStatusResponse`

| Campo | Tipo | Descrição |
|---|---|---|
| `id` | `UUID` | UUID da OS |
| `status` | `String` | `StatusOS` |
| `statusEntrega` | `String` | `StatusEntrega` |
| `dataEntrada` | `LocalDateTime` | `createdAt` da OS |

#### `TempoMedioResponse`

| Campo | Tipo | Descrição |
|---|---|---|
| `tempoMedioMinutos` | `Double` (nullable) | Média em minutos; `null` sem OS finalizadas |
| `porMecanico` | `Map<UUID, Double>` | Média por mecânico |

#### `ProblemDetail`

| Campo | Tipo | Descrição |
|---|---|---|
| `type` | `String` | Sempre `about:blank` |
| `title` | `String` | Reason phrase do status HTTP |
| `status` | `int` | Código HTTP |
| `detail` | `String` | Mensagem descritiva (PT-BR) |
| `instance` | `String` | Path da requisição (sem `/` inicial) |

Exemplo de erro `404`:

```json
{
  "type": "about:blank",
  "title": "Not Found",
  "status": 404,
  "detail": "Ordem de serviço não encontrada: 40142774-ba9a-4088-8955-2b1b104cea4d",
  "instance": "api/v1/os/40142774-ba9a-4088-8955-2b1b104cea4d"
}
```

Exemplo de erro `422`:

```json
{
  "type": "about:blank",
  "title": "Unprocessable Entity",
  "status": 422,
  "detail": "Transição inválida de RECEBIDA para EM_EXECUCAO",
  "instance": "api/v1/os/40142774-ba9a-4088-8955-2b1b104cea4d/iniciar-execucao"
}
```

---

## 5. Eventos publicados (SNS FIFO)

### 5.1 Topologia

| Item | Valor |
|---|---|
| Tópico | `os-events.fifo` (SNS FIFO) |
| `MessageGroupId` | `osUuid` (ordem estrita por OS) |
| `MessageDeduplicationId` | `eventId` |
| Atributo de mensagem | `eventType` (`String`) — usar em *filter policy* das assinaturas |
| `ContentBasedDeduplication` | `true` (Terraform); o relay sempre envia `MessageDeduplicationId` explícito |
| Garantia | *At-least-once* |
| Schema base | `docs/events/schemas/*.json` |

Cada serviço consumidor cria **sua própria fila SQS FIFO** e assina o tópico com a *filter policy* desejada.

### 5.2 Envelope comum

| Campo | Tipo | Obrigatório | Descrição |
|---|---|---|---|
| `eventId` | `string` (UUID) | sim | Identificador único do evento (chave de idempotência) |
| `eventType` | `string` | sim | Nome do evento (mesmo valor do atributo SNS) |
| `version` | `string` | sim | Versão do schema (`"1.0"`) |
| `osUuid` | `string` (UUID) | sim | UUID da Ordem de Serviço (`MessageGroupId`) |
| `occurredAt` | `string` (ISO-8601) | sim | Timestamp de geração no domínio |

> `version` e `eventType` são injetados na serialização do Outbox; os demais campos vêm do evento de domínio.

### 5.3 Fluxo de publicação (Transactional Outbox)

```text
Caso de uso (@Transactional)
   │  grava agregado
   │  grava evento em outbox_events (status = PENDING)   ← mesma transação
   ▼
OutboxRelayJob (@Scheduled a cada 5s)
   │  SELECT ... WHERE status = 'PENDING' ORDER BY created_at, id LIMIT 20
   │  publish → SNS (MessageGroupId = aggregate_id, MessageDeduplicationId = event_id)
   ├─ sucesso → status = PUBLISHED, published_at = now, last_error = null
   └─ falha   → attempts += 1, last_error = erro; attempts >= 10 → status = FAILED
```

| Parâmetro | Valor |
|---|---|
| Intervalo do relay | `5s` (`mekano.events.outbox-interval`) |
| Tamanho do lote | `20` eventos |
| Máximo de tentativas | `10` |
| Estados | `PENDING`, `PUBLISHED`, `FAILED` |
| Flag de ativação | `OS_OUTBOX_RELAY_ENABLED` (default `false`) |
| Destino | `OS_EVENTS_TOPIC_ARN` |

> ⚠️ Eventos em `FAILED` não são reprocessados automaticamente; exigem intervenção operacional.

### 5.4 Resumo dos eventos

| `eventType` | Quando é publicado | Principais consumidores | Schema |
|---|---|---|---|
| `OrdemDeServicoCriada` | Criação da OS (`RECEBIDA`) | Auditoria | [OrdemDeServicoCriada.json](events/schemas/OrdemDeServicoCriada.json) |
| `DiagnosticoFinalizado` | Fim do diagnóstico (`AGUARDANDO_APROVACAO`) | Orçamento, Auditoria | [DiagnosticoFinalizado.json](events/schemas/DiagnosticoFinalizado.json) |
| `OSExecucaoIniciada` | Início da execução (`EM_EXECUCAO`) | Auditoria | [OSExecucaoIniciada.json](events/schemas/OSExecucaoIniciada.json) |
| `OSFinalizada` | Fim da execução (`FINALIZADA`) | Pagamento, Estoque, WhatsApp, Auditoria | [OSFinalizada.json](events/schemas/OSFinalizada.json) |
| `OSCancelada` | Cancelamento manual ou por orçamento | Estoque, WhatsApp, Auditoria | [OSCancelada.json](events/schemas/OSCancelada.json) |
| `OSEntregue` | Entrega do veículo | Auditoria | [OSEntregue.json](events/schemas/OSEntregue.json) |
| `OsTransitioned` | Toda mudança de `StatusOS` | Auditoria | [OsTransitioned.json](events/schemas/OsTransitioned.json) |

Relação endpoint → eventos:

| Operação | Eventos publicados |
|---|---|
| `POST /os` | `OrdemDeServicoCriada`, `OsTransitioned` |
| `PUT /os/{id}` | — |
| `PUT /os/{id}/iniciar-diagnostico` | `OsTransitioned` |
| `PUT /os/{id}/finalizar-diagnostico` | `DiagnosticoFinalizado`, `OsTransitioned` |
| `PUT /os/{id}/iniciar-execucao` | `OSExecucaoIniciada`, `OsTransitioned` |
| `PUT /os/{id}/finalizar-execucao` | `OSFinalizada`, `OsTransitioned` |
| `PUT /os/{id}/cancelar` | `OSCancelada`, `OsTransitioned` |
| `PATCH /os/{id}/entregar` | `OSEntregue` (+ `OsTransitioned` se o status mudou) |
| `OrcamentoAprovado` (SQS) | `OsTransitioned` |
| `OrcamentoReprovado` / `OrcamentoExpirado` (SQS) | `OSCancelada`, `OsTransitioned` |
| `PagamentoConfirmado` (SQS) | — (apenas `statusEntrega`) |

### 5.5 `OrdemDeServicoCriada`

Campos:

| Campo | Tipo | Descrição |
|---|---|---|
| `eventId` | `uuid` | Idempotência |
| `eventType` | `"OrdemDeServicoCriada"` | — |
| `version` | `"1.0"` | — |
| `osUuid` | `uuid` | OS criada |
| `clienteUuid` | `uuid` | Cliente |
| `veiculoUuid` | `uuid` | Veículo |
| `descricaoProblema` | `string` | Problema relatado |
| `occurredAt` | `datetime` | Momento do evento |

```json
{
  "eventId": "3f9a1c2e-7b1a-4b6b-9c3d-111111111111",
  "eventType": "OrdemDeServicoCriada",
  "version": "1.0",
  "osUuid": "40142774-ba9a-4088-8955-2b1b104cea4d",
  "clienteUuid": "8d4c2b10-0000-4000-8000-000000000001",
  "veiculoUuid": "7b2a1f30-0000-4000-8000-000000000002",
  "descricaoProblema": "Barulho no freio dianteiro ao frear",
  "occurredAt": "2026-12-10T14:02:11"
}
```

### 5.6 `DiagnosticoFinalizado`

Campos:

| Campo | Tipo | Descrição |
|---|---|---|
| `eventId` | `uuid` | Idempotência |
| `eventType` | `"DiagnosticoFinalizado"` | — |
| `version` | `"1.0"` | — |
| `osUuid` | `uuid` | OS |
| `clienteUuid` | `uuid` | Cliente |
| `descricao` | `string \| null` | Resumo do diagnóstico |
| `itens[]` | array | Snapshot dos itens |
| `itens[].referenciaUuid` | `uuid` | Peça/serviço |
| `itens[].tipo` | `PECA \| SERVICO` | Tipo |
| `itens[].descricao` | `string` | Descrição no momento do snapshot |
| `itens[].valorUnitario` | `number` | Valor unitário |
| `itens[].quantidade` | `integer` | Quantidade |
| `valorTotal` | `number` | Soma dos itens |
| `occurredAt` | `datetime` | Momento do evento |

```json
{
  "eventId": "4a8b2d3f-8c2b-4c7c-ad4e-222222222222",
  "eventType": "DiagnosticoFinalizado",
  "version": "1.0",
  "osUuid": "40142774-ba9a-4088-8955-2b1b104cea4d",
  "clienteUuid": "8d4c2b10-0000-4000-8000-000000000001",
  "descricao": "Necessária troca de pastilhas e disco dianteiro",
  "itens": [
    {
      "referenciaUuid": "9a1b2c3d-0000-4000-8000-000000000002",
      "tipo": "PECA",
      "descricao": "Pastilha de freio dianteira",
      "valorUnitario": 120.00,
      "quantidade": 2
    },
    {
      "referenciaUuid": "1a2b3c4d-0000-4000-8000-000000000003",
      "tipo": "SERVICO",
      "descricao": "Alinhamento de rodas",
      "valorUnitario": 80.00,
      "quantidade": 1
    }
  ],
  "valorTotal": 320.00,
  "occurredAt": "2026-12-10T17:30:00"
}
```

> O Orçamento pode gerar a proposta **sem consultar a OS de volta**: o evento já contém o snapshot completo.

### 5.7 `OSExecucaoIniciada`

Campos:

| Campo | Tipo | Descrição |
|---|---|---|
| `eventId` | `uuid` | Idempotência |
| `eventType` | `"OSExecucaoIniciada"` | — |
| `version` | `"1.0"` | — |
| `osUuid` | `uuid` | OS |
| `mecanicoUuid` | `uuid` | Mecânico responsável |
| `observacao` | `string \| null` | Observação inicial |
| `occurredAt` | `datetime` | Momento do evento |

```json
{
  "eventId": "5b9c3e4a-9d3c-4d8d-be5f-333333333333",
  "eventType": "OSExecucaoIniciada",
  "version": "1.0",
  "osUuid": "40142774-ba9a-4088-8955-2b1b104cea4d",
  "mecanicoUuid": "6f5e4d3c-0000-4000-8000-000000000030",
  "observacao": "Início do serviço",
  "occurredAt": "2026-12-11T10:00:00"
}
```

### 5.8 `OSFinalizada`

Campos:

| Campo | Tipo | Descrição |
|---|---|---|
| `eventId` | `uuid` | Idempotência |
| `eventType` | `"OSFinalizada"` | — |
| `version` | `"1.0"` | — |
| `osUuid` | `uuid` | OS |
| `clienteUuid` | `uuid` | Cliente |
| `orcamentoUuid` | `uuid \| null` | Orçamento aprovado |
| `valorTotal` | `number` | Total dos itens |
| `occurredAt` | `datetime` | Momento do evento |

```json
{
  "eventId": "6c0d4f5b-0e4d-4e9e-cf6a-444444444444",
  "eventType": "OSFinalizada",
  "version": "1.0",
  "osUuid": "40142774-ba9a-4088-8955-2b1b104cea4d",
  "clienteUuid": "8d4c2b10-0000-4000-8000-000000000001",
  "orcamentoUuid": "b2c3d4e5-0000-4000-8000-000000000020",
  "valorTotal": 320.00,
  "occurredAt": "2026-12-11T12:45:00"
}
```

> Usado pelo **Pagamento** para gerar a cobrança e pelo **Estoque** para baixa definitiva (além do `CONSUMO` síncrono).

### 5.9 `OSCancelada`

Campos:

| Campo | Tipo | Descrição |
|---|---|---|
| `eventId` | `uuid` | Idempotência |
| `eventType` | `"OSCancelada"` | — |
| `version` | `"1.0"` | — |
| `osUuid` | `uuid` | OS |
| `orcamentoUuid` | `uuid \| null` | Orçamento associado, se houver |
| `motivo` | `string \| null` | Motivo do cancelamento |
| `occurredAt` | `datetime` | Momento do evento |

```json
{
  "eventId": "7d1e5a6c-1f5e-4f0f-da7b-555555555555",
  "eventType": "OSCancelada",
  "version": "1.0",
  "osUuid": "40142774-ba9a-4088-8955-2b1b104cea4d",
  "orcamentoUuid": "b2c3d4e5-0000-4000-8000-000000000020",
  "motivo": "Cliente desistiu do serviço",
  "occurredAt": "2026-12-11T13:10:00"
}
```

### 5.10 `OSEntregue`

Campos:

| Campo | Tipo | Descrição |
|---|---|---|
| `eventId` | `uuid` | Idempotência |
| `eventType` | `"OSEntregue"` | — |
| `version` | `"1.0"` | — |
| `osUuid` | `uuid` | OS |
| `recebidoPor` | `string` | Nome de quem retirou |
| `occurredAt` | `datetime` | Momento do evento |

```json
{
  "eventId": "8e2f6b7d-2a6f-4a1a-eb8c-666666666666",
  "eventType": "OSEntregue",
  "version": "1.0",
  "osUuid": "40142774-ba9a-4088-8955-2b1b104cea4d",
  "recebidoPor": "João da Silva",
  "occurredAt": "2026-12-11T16:20:00"
}
```

### 5.11 `OsTransitioned`

Evento genérico emitido em **toda** mudança de `StatusOS`. É a fonte para a Auditoria.

| Campo | Tipo | Descrição |
|---|---|---|
| `eventId` | `uuid` | Idempotência |
| `eventType` | `"OsTransitioned"` | — |
| `version` | `"1.0"` | — |
| `osUuid` | `uuid` | OS |
| `statusAnterior` | `StatusOS \| null` | `null` na criação |
| `statusNovo` | `StatusOS` | Novo status |
| `observacao` | `string \| null` | Contexto da transição |
| `occurredAt` | `datetime` | Momento do evento |

```json
{
  "eventId": "9f3a7c8e-3b7a-4b2b-fc9d-777777777777",
  "eventType": "OsTransitioned",
  "version": "1.0",
  "osUuid": "40142774-ba9a-4088-8955-2b1b104cea4d",
  "statusAnterior": "AGUARDANDO_APROVACAO",
  "statusNovo": "AGUARDANDO_EXECUCAO",
  "observacao": "Orçamento aprovado: b2c3d4e5-0000-4000-8000-000000000020",
  "occurredAt": "2026-12-11T09:15:00"
}
```

---

## 6. Eventos consumidos (SQS FIFO)

### 6.1 Topologia

| Item | Valor |
|---|---|
| Fila | `os-inbound.fifo` (SQS FIFO) |
| DLQ | `os-inbound-dlq.fifo` |
| Redrive | `maxReceiveCount = 5` |
| Retenção DLQ | 14 dias |
| Visibility timeout | 60s |
| Consumo | Polling a cada `5s` (`mekano.events.sqs-poll-interval`), até 10 mensagens, `waitTimeSeconds = 1` |
| Flag de ativação | `OS_SQS_CONSUMER_ENABLED` (default `false`) |
| URL da fila | `OS_INBOUND_QUEUE_URL` (vazio = consumer desligado) |

A OS consome eventos produzidos por **Orçamento** e **Pagamento**. A fila aceita tanto o JSON direto quanto o envelope SNS (`{"Message": "<json>"}`).

### 6.2 Payload

[`OsInboundEventPayload`](events/schemas/OsInboundEvent.json)

| Campo | Tipo | Obrigatório | Descrição |
|---|---|---|---|
| `eventId` | `uuid` | sim | Idempotência |
| `eventType` | `string` | sim | Nome do evento |
| `osUuid` | `uuid` | sim | OS alvo |
| `orcamentoUuid` | `uuid` | não | Usado por `OrcamentoAprovado` |
| `motivo` | `string` | não | Usado por reprovação/expiração |

Campos desconhecidos são ignorados (`@JsonIgnoreProperties(ignoreUnknown = true)`).

Exemplo (JSON direto no corpo da mensagem):

```json
{
  "eventId": "a1b2c3d4-0000-4000-8000-000000000001",
  "eventType": "OrcamentoAprovado",
  "osUuid": "40142774-ba9a-4088-8955-2b1b104cea4d",
  "orcamentoUuid": "b2c3d4e5-0000-4000-8000-000000000020"
}
```

Exemplo (envelope SNS):

```json
{
  "Type": "Notification",
  "MessageId": "0b8f...",
  "TopicArn": "arn:aws:sns:us-east-1:000000000000:os-events.fifo",
  "Message": "{\"eventId\":\"a1b2c3d4-0000-4000-8000-000000000001\",\"eventType\":\"OrcamentoAprovado\",\"osUuid\":\"40142774-ba9a-4088-8955-2b1b104cea4d\",\"orcamentoUuid\":\"b2c3d4e5-0000-4000-8000-000000000020\"}",
  "MessageAttributes": {
    "eventType": { "Type": "String", "Value": "OrcamentoAprovado" }
  }
}
```

### 6.3 Eventos suportados

| `eventType` | Produtor | Campos esperados | Efeito na OS | Eventos publicados |
|---|---|---|---|---|
| `OrcamentoAprovado` | Orçamento | `eventId`, `eventType`, `osUuid`, `orcamentoUuid` | `AGUARDANDO_APROVACAO → AGUARDANDO_EXECUCAO`; grava `orcamentoUuid` e `dataAprovacao`; reserva peças (`RESERVA`) | `OsTransitioned` |
| `OrcamentoReprovado` | Orçamento | `eventId`, `eventType`, `osUuid`, `motivo` (opcional) | Cancela a OS; `motivo` ausente usa o próprio `eventType` | `OSCancelada`, `OsTransitioned` |
| `OrcamentoExpirado` | Orçamento | `eventId`, `eventType`, `osUuid`, `motivo` (opcional) | Cancela a OS; `motivo` ausente usa o próprio `eventType` | `OSCancelada`, `OsTransitioned` |
| `PagamentoConfirmado` | Pagamento | `eventId`, `eventType`, `osUuid` | `FINALIZADA` + `NAO_LIBERADA → LIBERADA_PARA_ENTREGA` (idempotente) | — |

Regras de idempotência e tolerância:

- `OrcamentoAprovado`: se a OS **não** está em `AGUARDANDO_APROVACAO` e o `orcamentoUuid` recebido é igual ao já gravado, o evento é tratado como repetição e não altera nada.
- `OrcamentoReprovado` / `OrcamentoExpirado`: se a OS já está `CANCELADA`, retorna sem efeito.
- `PagamentoConfirmado`: se a entrega já foi liberada ou concluída, não altera nada.
- `eventType` desconhecido: registrado em `DEBUG` e marcado como processado (não trava a fila).
- `eventId`, `eventType` ou `osUuid` ausentes, ou JSON inválido: lança exceção, a mensagem **não é apagada** e será reentregue (DLQ após 5 tentativas).

### 6.4 Idempotência e falhas

```text
poll() a cada 5s
  └─ recebe até 10 mensagens
       └─ processarMensagem(body)
            ├─ alreadyProcessed(eventId)? → ignora (não reprocessa)
            ├─ executa efeito (switch eventType)
            └─ markProcessed(eventId, eventType)   → tabela processed_events
       └─ sucesso: deleteMessage(receiptHandle)
       └─ erro: log WARN; mensagem permanece na fila → reentrega → DLQ
```

| Tabela | Papel |
|---|---|
| `processed_events` | `evento_id` único, `tipo_evento`, `processado_em` — garante idempotência |

### 6.5 Exemplos

`OrcamentoReprovado`:

```json
{
  "eventId": "a1b2c3d4-0000-4000-8000-000000000002",
  "eventType": "OrcamentoReprovado",
  "osUuid": "40142774-ba9a-4088-8955-2b1b104cea4d",
  "motivo": "Cliente recusou o valor"
}
```

`OrcamentoExpirado`:

```json
{
  "eventId": "a1b2c3d4-0000-4000-8000-000000000003",
  "eventType": "OrcamentoExpirado",
  "osUuid": "40142774-ba9a-4088-8955-2b1b104cea4d"
}
```

`PagamentoConfirmado`:

```json
{
  "eventId": "a1b2c3d4-0000-4000-8000-000000000004",
  "eventType": "PagamentoConfirmado",
  "osUuid": "40142774-ba9a-4088-8955-2b1b104cea4d"
}
```

---

## 7. Integrações síncronas de saída

A OS consulta outros contextos por REST, sempre com o header `Authorization` da requisição atual propagado.

### 7.1 Registry API (`REGISTRY_URL`)

Contratos consumidos (somente leitura):

| Método | Path | Uso | Response |
|---|---|---|---|
| `GET` | `/api/v4/clientes/{uuid}` | Validar cliente ativo | [`ClienteClientResponse`](#clienteclientresponse) |
| `GET` | `/api/v4/veiculos/{uuid}` | Validar veículo ativo e dono | [`VeiculoClientResponse`](#veiculoclientresponse) |
| `GET` | `/api/v4/servicos/{uuid}` | Snapshot de serviço | [`ServicoClientResponse`](#servicoclientresponse) |
| `GET` | `/api/v4/pecas/{uuid}` | Snapshot de peça | [`PecaClientResponse`](#pecaclientresponse) |

#### `ClienteClientResponse`

| Campo | Tipo | Descrição |
|---|---|---|
| `uuid` | `UUID` | Identificador |
| `isActive` | `Boolean` | `true` = cliente apto |

```json
{ "uuid": "8d4c2b10-0000-4000-8000-000000000001", "isActive": true }
```

#### `VeiculoClientResponse`

| Campo | Tipo | Descrição |
|---|---|---|
| `uuid` | `UUID` | Identificador |
| `clienteUuid` | `UUID` | Dono do veículo |
| `isActive` | `Boolean` | `true` = veículo apto |

```json
{
  "uuid": "7b2a1f30-0000-4000-8000-000000000002",
  "clienteUuid": "8d4c2b10-0000-4000-8000-000000000001",
  "isActive": true
}
```

#### `ServicoClientResponse`

| Campo | Tipo | Descrição |
|---|---|---|
| `uuid` | `UUID` | Identificador |
| `nome` | `String` | Nome do serviço (preferido como descrição) |
| `descricao` | `String` | Descrição (fallback se `nome` vazio) |
| `valorUnitario` | `BigDecimal` | Valor de tabela |
| `isActive` | `Boolean` | `true` = disponível |

```json
{
  "uuid": "1a2b3c4d-0000-4000-8000-000000000003",
  "nome": "Alinhamento de rodas",
  "descricao": "Alinhamento e balanceamento",
  "valorUnitario": 80.00,
  "isActive": true
}
```

#### `PecaClientResponse`

| Campo | Tipo | Descrição |
|---|---|---|
| `uuid` | `UUID` | Identificador |
| `descricao` | `String` | Descrição da peça |
| `valorUnitario` | `BigDecimal` | Valor de tabela |
| `isActive` | `Boolean` | `true` = disponível |

```json
{
  "uuid": "9a1b2c3d-0000-4000-8000-000000000002",
  "descricao": "Pastilha de freio dianteira",
  "valorUnitario": 120.00,
  "isActive": true
}
```

Comportamento:

- `404` no Registry → tratado como “não encontrado/inativo” (não propaga erro).
- `isActive != true` → considerado inexistente.
- Veículo precisa ter `clienteUuid` igual ao cliente informado na OS.
- Circuit breaker/retry/timeout + cache Caffeine (ver [7.3](#73-resiliência-e-cache)).

### 7.2 Supplies API (`SUPPLIES_URL`)

Movimentação de estoque disparada pela OS:

| Método | Path | Uso |
|---|---|---|
| `POST` | `/api/v4/internal/estoque/movimentos` | Reserva, consumo e liberação de peças |

[`MovimentarEstoqueClientRequest`](#movimentarestoqueclientrequest):

| Campo | Tipo | Descrição |
|---|---|---|
| `pecaUuid` | `UUID` | UUID da peça |
| `tipo` | `String` | `RESERVA`, `CONSUMO` ou `LIBERACAO` |
| `quantidade` | `Long` | Quantidade movimentada |
| `origem` | `String` | Sempre `"EXTERNO"` |
| `referenciaUuid` | `UUID` | UUID da OS (`osUuid`) |
| `idempotencyKey` | `String` | `os:{osUuid}:{tipo_minúsculo}:{pecaUuid}` |

```json
{
  "pecaUuid": "9a1b2c3d-0000-4000-8000-000000000002",
  "tipo": "RESERVA",
  "quantidade": 2,
  "origem": "EXTERNO",
  "referenciaUuid": "40142774-ba9a-4088-8955-2b1b104cea4d",
  "idempotencyKey": "os:40142774-ba9a-4088-8955-2b1b104cea4d:reserva:9a1b2c3d-0000-4000-8000-000000000002"
}
```

Quando cada movimento ocorre:

| Operação da OS | `tipo` enviado |
|---|---|
| `OrcamentoAprovado` (SQS) | `RESERVA` |
| `PUT /os/{id}/finalizar-execucao` | `CONSUMO` |
| `PUT /os/{id}/cancelar` (se estava `AGUARDANDO_EXECUCAO`) | `LIBERACAO` |
| `OrcamentoReprovado` / `OrcamentoExpirado` (se estava `AGUARDANDO_EXECUCAO`) | `LIBERACAO` |

Respostas esperadas:

| Status | Significado para a OS |
|---|---|
| `200` | Movimento já aplicado (idempotente) — tratado como sucesso |
| `201` | Movimento aplicado — tratado como sucesso |
| `409` | Saldo insuficiente → OS devolve `409` com `detail` de estoque insuficiente |

### 7.3 Resiliência e cache

| Integração | Retry | Timeout | Circuit Breaker | Cache |
|---|---|---|---|---|
| Cliente | 2 (delay 200ms) | 2s | volume 4, ratio 0.5, delay 5s | `clientes` — TTL 60s, máx. 100 |
| Veículo | 2 (delay 200ms) | 2s | volume 4, ratio 0.5, delay 5s | `veiculos` — TTL 60s, máx. 100 |
| Serviço | 2 (delay 200ms) | 2s | volume 4, ratio 0.5, delay 5s | `servicos` — TTL 120s, máx. 200 |
| Peça | 2 (delay 200ms) | 2s | volume 4, ratio 0.5, delay 5s | `pecas` — TTL 60s, máx. 200 |
| Estoque | 2 (delay 200ms) | 3s | volume 4, ratio 0.5, delay 5s | — |

- `AppException` não sofre retry no estoque (`abortOn`/`skipOn`).
- Cache local (Caffeine) — não é compartilhado entre réplicas; TTLs acima.
- Cache de OS por UUID: `ordens_servico`, TTL 30s, máx. 500 (invalidado em escrita).

---

## 8. Schema do banco

Banco exclusivo do serviço (PostgreSQL 16; H2 em testes). Migrations Flyway em `os-infrastructure/src/main/resources/db/migration` (atual: `V1__create_os_tables.sql`).

### 8.1 `ordens_de_servico`

| Coluna | Tipo | Nulo | Default | Observações |
|---|---|---|---|---|
| `id` | `BIGINT` | não | identity | PK interna (não exposta) |
| `uuid` | `UUID` | não | — | Identificador público, único |
| `cliente_uuid` | `UUID` | não | — | Sem FK cross-contexto |
| `veiculo_uuid` | `UUID` | não | — | Sem FK cross-contexto |
| `descricao_problema` | `VARCHAR(500)` | não | — | — |
| `status` | `VARCHAR(30)` | não | — | `StatusOS` |
| `status_entrega` | `VARCHAR(30)` | não | `NAO_LIBERADA` | `StatusEntrega` |
| `motivo_cancelamento` | `VARCHAR(500)` | sim | — | — |
| `orcamento_uuid` | `UUID` | sim | — | Sem FK cross-contexto |
| `data_aprovacao` | `TIMESTAMP` | sim | — | — |
| `mecanico_uuid` | `UUID` | sim | — | Sem FK cross-contexto |
| `execucao_iniciada_em` | `TIMESTAMP` | sim | — | Base do tempo médio |
| `execucao_finalizada_em` | `TIMESTAMP` | sim | — | Base do tempo médio |
| `observacao_execucao` | `VARCHAR(1000)` | sim | — | — |
| `entregue_em` | `TIMESTAMP` | sim | — | — |
| `recebido_por` | `VARCHAR(200)` | sim | — | — |
| `version` | `BIGINT` | não | `0` | Controle otimista |
| `created_at` | `TIMESTAMP` | não | — | Data de entrada |
| `updated_at` | `TIMESTAMP` | sim | — | — |
| `created_by` / `updated_by` | `UUID` | sim | — | Auditoria (subject do JWT) |
| `deleted_at` | `TIMESTAMP` | sim | — | Soft delete |
| `is_active` | `BOOLEAN` | não | `true` | Soft delete |

Índices: `idx_os_status_active (status, is_active)`, `idx_os_cliente (cliente_uuid)`, `idx_os_veiculo (veiculo_uuid)`.

### 8.2 `os_itens`

| Coluna | Tipo | Nulo | Observações |
|---|---|---|---|
| `id` | `BIGINT` | não | PK interna |
| `uuid` | `UUID` | não | Identificador público |
| `os_id` | `BIGINT` | não | FK → `ordens_de_servico(id)` `ON DELETE CASCADE` |
| `referencia_uuid` | `UUID` | não | Peça/serviço no catálogo |
| `tipo` | `VARCHAR(20)` | não | `PECA`/`SERVICO` |
| `descricao` | `VARCHAR(255)` | não | Snapshot |
| `valor_unitario` | `NUMERIC(15,2)` | não | Snapshot |
| `quantidade` | `BIGINT` | não | — |
| `created_at` | `TIMESTAMP` | não | — |
| `updated_at` | `TIMESTAMP` | sim | — |
| `created_by` / `updated_by` | `UUID` | sim | Auditoria |
| `deleted_at` | `TIMESTAMP` | sim | Soft delete |
| `is_active` | `BOOLEAN` | não | Default `true` |

Índice: `idx_os_itens_os_id (os_id)`.

### 8.3 `processed_events`

| Coluna | Tipo | Nulo | Observações |
|---|---|---|---|
| `id` | `BIGINT` | não | PK |
| `evento_id` | `UUID` | não | **Único** — chave de idempotência |
| `tipo_evento` | `VARCHAR(100)` | não | `eventType` processado |
| `processado_em` | `TIMESTAMP` | não | Momento do processamento |

### 8.4 `outbox_events`

| Coluna | Tipo | Nulo | Observações |
|---|---|---|---|
| `id` | `BIGINT` | não | PK |
| `event_id` | `UUID` | não | **Único** — vai como `MessageDeduplicationId` |
| `aggregate_id` | `UUID` | não | `osUuid` — vai como `MessageGroupId` |
| `event_type` | `VARCHAR(100)` | não | Atributo SNS `eventType` |
| `payload` | `TEXT` | não | JSON completo do evento |
| `status` | `VARCHAR(20)` | não | `PENDING` / `PUBLISHED` / `FAILED` |
| `attempts` | `INT` | não | Default `0` |
| `last_error` | `TEXT` | sim | Último erro de publicação |
| `created_at` | `TIMESTAMP` | não | Ordenação do relay |
| `published_at` | `TIMESTAMP` | sim | Momento da publicação |

Índice: `idx_outbox_status_created (status, created_at)`.

---

## 9. Configuração

### 9.1 Variáveis de ambiente

| Variável | Default | Descrição |
|---|---|---|
| `QUARKUS_HTTP_PORT` | `8080` | Porta HTTP |
| `DB_URL` | `jdbc:postgresql://localhost:5435/mekano_os` | JDBC do banco exclusivo |
| `DB_USER` | `mekano_os` | Usuário do banco |
| `DB_PASSWORD` | `mekano_os` | Senha do banco |
| `JWT_PUBLIC_KEY_LOCATION` | `publicKey.pem` | Chave pública EdDSA |
| `REGISTRY_URL` | `http://localhost:8081` | Base do Registry API |
| `SUPPLIES_URL` | `http://localhost:8082` | Base do Supplies API |
| `AWS_REGION` | `us-east-1` | Região SNS/SQS |
| `AWS_ENDPOINT_OVERRIDE` | vazio (dev: `http://localhost:4566`) | Endpoint LocalStack |
| `OS_EVENTS_TOPIC_ARN` | `arn:aws:sns:us-east-1:000000000000:os-events.fifo` | Tópico de saída |
| `OS_INBOUND_QUEUE_URL` | vazio | Fila de entrada (vazio desliga o consumer) |
| `OS_OUTBOX_RELAY_ENABLED` | `false` | Habilita publicação no SNS |
| `OS_SQS_CONSUMER_ENABLED` | `false` | Habilita consumo do SQS |
| `quarkus.mekano.events.outbox-interval` (`MEKANO_EVENTS_OUTBOX_INTERVAL`) | `5s` | Intervalo do relay |
| `quarkus.mekano.events.sqs-poll-interval` (`MEKANO_EVENTS_SQS_POLL_INTERVAL`) | `5s` | Intervalo do polling SQS |

> Em Kubernetes (`k8s/base/configmap.yaml`) `OS_OUTBOX_RELAY_ENABLED` e `OS_SQS_CONSUMER_ENABLED` vêm como `"true"`.

### 9.2 Ambiente local

| Componente | Porta | Observação |
|---|---|---|
| OS Service | `8080` | `make dev` |
| PostgreSQL | `5435` | `docker-compose` (evita conflito com Registry 5433 e Supplies 5434) |
| LocalStack | `4566` | SNS + SQS |
| Registry (mock) | `8081` | `REGISTRY_URL` |
| Supplies (mock) | `8082` | `SUPPLIES_URL` |

Credenciais AWS estáticas (`test`/`test`) são usadas no LocalStack e nos testes.

---

## 10. Checklist de integração e observações

### 10.1 Checklist para consumidores de eventos

- [ ] Criar fila **SQS FIFO** própria (uma por serviço) e DLQ com redrive.
- [ ] Assinar o tópico `os-events.fifo` com *filter policy* por `eventType` (atributo da mensagem).
- [ ] Persistir `eventId` e ignorar duplicatas (entrega *at-least-once*).
- [ ] Ignorar campos desconhecidos (`@JsonIgnoreProperties(ignoreUnknown = true)`).
- [ ] Tratar `version` para evolução de schema (mudanças incompatíveis sobem a versão).
- [ ] Usar `osUuid` como chave de agregação/ordenação.
- [ ] Consultar `GET /api/v1/os/{id}` ou `/{id}/status` quando precisar do estado atual.

### 10.2 Checklist para produtores de eventos (Orçamento/Pagamento)

- [ ] Enviar para `os-inbound.fifo` (ou assinar o tópico com filtro para ela).
- [ ] Sempre enviar `eventId` (UUID único), `eventType` e `osUuid`.
- [ ] `OrcamentoAprovado` deve enviar `orcamentoUuid`.
- [ ] `OrcamentoReprovado`/`OrcamentoExpirado` podem enviar `motivo` (fallback = `eventType`).
- [ ] Garantir idempotência: a OS descarta `eventId` repetido.

### 10.3 Observações e limitações atuais

1. **Endpoints abertos:** `POST /os`, `GET /os`, `GET /os/filtro` e `GET /os/tempo-medio` estão sem `@RolesAllowed` ativo (anotação comentada). Recomenda-se corrigir antes de expor publicamente.
2. **`GET /os/filtro` sem paginação completa:** retorna array simples; `page`/`size` apenas recortam, sem `totalElements`.
3. **Sem eventos em `PUT /os/{id}` e em `PagamentoConfirmado`:** a atualização cadastral e a liberação de entrega não geram evento de domínio (a liberação altera apenas `statusEntrega`, não `StatusOS`).
4. **`descricao` do diagnóstico não é persistida:** existe apenas no evento `DiagnosticoFinalizado` e na observação do `OsTransitioned`.
5. **`finalizar-execucao` aceita body vazio:** `observacao` é opcional.
6. **Tempo médio:** calculado em minutos, ignora OS sem `execucaoIniciadaEm`/`execucaoFinalizadaEm`.
7. **`sort` inválido não retorna erro:** cai silenciosamente para `createdAt`.
8. **Flags de mensageria:** relay e consumer vêm **desligados** por default; em produção são habilitados pelo ConfigMap.
9. **Eventos `FAILED`:** após 10 tentativas o evento deixa de ser publicado e não há retry automático.
10. **`@Transactional` em `processarMensagem`:** o método é auto-invocado por `poll()` (via `this`), portanto a anotação não passa pelo proxy CDI. As operações de leitura/escrita executam sem transação explícita nesse caminho — ponto de atenção para atomicidade entre marcação de processamento e efeito.
11. **`ContentBasedDeduplication`:** `true` no Terraform; o relay sempre envia `MessageDeduplicationId`, então a deduplicação é determinística por `eventId`. `docs/events/README.md` menciona `false` — divergência apenas documental.
12. **Sem endpoint de exclusão:** `markAsDeleted` existe no repositório, mas não há `DELETE` exposto.
13. **`clientePossuiOsAtiva`:** existe no port de serviço (usado internamente), sem endpoint REST correspondente hoje.

---

## Referências

- [Contratos de eventos](events/README.md)
- [Schemas JSON](events/schemas/)
- [Plano do microserviço](PLANO_MICROSERVICO.md)
- Swagger UI: `http://localhost:8080/q/swagger-ui`
- OpenAPI: `http://localhost:8080/q/openapi`

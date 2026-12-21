# API e Eventos — Mekano OS Service

Referência dos contratos **REST** e **SNS/SQS** do `Mekano-OS-Service-API`, conforme o código deste repositório. Os payloads dos eventos estão em [`events/README.md`](events/README.md) e [`events/schemas/`](events/schemas/).

| Item | Valor |
|---|---|
| Prefixo REST | `/api/v1` (porta `8080`) |
| Erros | `application/problem+json` |
| Autenticação | JWT EdDSA, issuer `mekano-api` (somente validação) |
| Tópico de saída | SNS FIFO `os-events.fifo` |
| Fila de entrada | SQS FIFO `os-inbound.fifo` + DLQ `os-inbound-dlq.fifo` |

## 1. Convenções

| Tema | Regra |
|---|---|
| Identificadores | `uuid` e campos `*Uuid`; a PK numérica não é exposta |
| Timestamps | `YYYY-MM-DDTHH:mm:ssZ` (UTC) |
| Datas de filtro (`dataInicio`, `dataFim`) | `YYYY-MM-DD`, comparadas com o dia em **UTC** |
| Paginação | `page` (0-based, default `0`), `size` (default `20`, limitado a 1..100) |
| Ordenação de `GET /os` | `sort=campo,direção`; campos `criadoEm` (ou `createdAt`), `status`, `descricaoProblema`; default `criadoEm,desc` |
| Correlação | `X-Correlation-Id` é lido ou gerado e devolvido na resposta |

### 1.1 Erros

```json
{ "type": "about:blank", "title": "Bad Request", "status": 400, "detail": "Dados de entrada inválidos",
  "instance": "/api/v1/os",
  "errors": [ { "field": "descricaoProblema", "message": "Descrição do problema é obrigatória" },
              { "field": "itens[0].quantidade", "message": "Quantidade deve ser maior que zero" } ] }
```

`errors[]` só aparece em erro de validação de entrada (400). Demais códigos: `401` sem token, `403` perfil sem permissão, `404` recurso inexistente ou inativo, `409` transição ou estado incompatível, `422` regra de negócio (ex.: veículo de outro cliente, diagnóstico sem itens).

## 2. Endpoints

O `administrador` herda `recepcionista`, `mecanico` e `almoxarife`.

| Método e rota | Perfis | Efeito |
|---|---|---|
| `POST /os` | recepcionista | Cria em `RECEBIDA` (`201` + `Location`) |
| `GET /os` | recepcionista, mecanico | Lista paginada |
| `GET /os/filtro` | recepcionista, mecanico | Fila: `status`, `clienteId`, `veiculoId`, `dataInicio`, `dataFim`; sem `status`, exclui finalizadas e entregues |
| `GET /os/tempo-medio` | recepcionista | Tempo médio de execução em minutos, por mecânico |
| `GET /os/{uuid}` | recepcionista, mecanico, cliente (só a própria) | OS com itens |
| `GET /os/{uuid}/status` | recepcionista, mecanico, almoxarife, cliente (só a própria), `service:execution` | Status resumido |
| `GET /os/{uuid}/detalhamento` | recepcionista, mecanico, cliente (só a própria) | OS, itens e histórico de status |
| `PUT /os/{uuid}` | recepcionista | Altera dados (só em `RECEBIDA`) |
| `PUT /os/{uuid}/iniciar-diagnostico` | mecanico, `service:execution` | `RECEBIDA` → `EM_DIAGNOSTICO` |
| `PUT /os/{uuid}/finalizar-diagnostico` `{descricao, itens[]}` | mecanico, `service:execution` | → `AGUARDANDO_APROVACAO` |
| `PUT /os/{uuid}/iniciar-execucao` `{mecanicoUuid, observacao}` | mecanico, `service:execution` | → `EM_EXECUCAO` |
| `PUT /os/{uuid}/cancelar` `{motivo}` | recepcionista, mecanico | Cancela até `EM_EXECUCAO` |
| `PATCH /os/{uuid}/entregar` `{recebidoPor}` | recepcionista | → `ENTREGUE` |
| `GET /internal/os/nao-encerradas?clienteUuid=&pecaUuid=` | `service:registry` | `{existe, total}` |

Não existe `finalizar-execucao`: a finalização só ocorre ao consumir `ExecucaoFinalizada`.

### 2.1 Respostas

`OrdemDeServicoResponse`: `uuid`, `clienteUuid`, `veiculoUuid`, `descricaoProblema`, `status`, `statusEntrega`, `motivoCancelamento`, `orcamentoUuid`, `dataAprovacao`, `mecanicoUuid`, `execucaoIniciadaEm`, `execucaoFinalizadaEm`, `observacaoExecucao`, `entregueEm`, `recebidoPor`, `criadoEm`, `atualizadoEm`, `valorTotalItens`, `itens[{uuid, referenciaUuid, tipo, descricao, valorUnitario, quantidade, valorTotal}]`.

`atualizadoEm` é igual a `criadoEm` enquanto a OS não for alterada. O detalhamento acrescenta `historico[{statusAnterior, statusNovo, usuarioId, perfil, ocorridoEm, observacao}]`.

`GET /os/{uuid}/status`: `uuid`, `status`, `statusEntrega`, `criadoEm`, `atualizadoEm`.

Listas: `{content[], page, size, totalElements, totalPages}`.

## 3. Ciclo de vida

```text
RECEBIDA → EM_DIAGNOSTICO → AGUARDANDO_APROVACAO → AGUARDANDO_EXECUCAO → EM_EXECUCAO → FINALIZADA → ENTREGUE
```

- Cancelamento vale até `EM_EXECUCAO`; `FINALIZADA` não cancela. `CANCELADA` pode ir a `ENTREGUE`, mesmo sem pagamento.
- Entrega de OS `FINALIZADA` exige `statusEntrega = LIBERADA_PARA_ENTREGA`.
- Compensações: `CobrancaFalhou` (`FINALIZADA` → `EM_EXECUCAO`) e `ReservaPecasRecusada` (`AGUARDANDO_EXECUCAO` → `AGUARDANDO_APROVACAO`).

## 4. Eventos

A OS publica por Transactional Outbox (relay a cada 5s, até 10 tentativas, depois `FAILED`) e consome de `os-inbound.fifo`. Ela não chama Supplies nem Billing por REST. Lista e campos em [`events/README.md`](events/README.md).

### 4.1 Tratamento das mensagens consumidas

| Situação | Comportamento |
|---|---|
| Aplicada com sucesso | Gravada em `processed_events` na mesma transação e apagada da fila |
| `eventId` já processado | Ignorada |
| Evento fora do estado esperado (ex.: `ExecucaoFinalizada` em OS `CANCELADA`, aprovação de orçamento que não é o vigente) | Ignorada com `WARN`, marcada como processada; não vai à DLQ |
| JSON ilegível, `eventId`/`osUuid` ausentes, ou item de adendo sem `referenciaUuid`, `tipo`, `descricao`, `valorUnitario` ou `quantidade` | Vai direto à DLQ, sem reentrega (RN-047) |
| Outra falha (banco, OS inexistente etc.) | Reentrega até `OS_INBOUND_MAX_RECEIVE_COUNT` e então redrive para a DLQ |
| `eventType` desconhecido | Ignorada com `WARN` |

Os itens de `OrcamentoGerado` só são lidos quando `tipo = ADENDO`.

## 5. Integração síncrona de saída

Somente o Registry (`REGISTRY_URL`), para validar cliente e veículo e obter o snapshot de peças e serviços: `GET /api/v4/{clientes|veiculos|pecas|servicos}/{uuid}`. O header `Authorization` da requisição é propagado; há retry, timeout, circuit breaker e cache local.

## 6. Configuração

| Variável | Default | Descrição |
|---|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Postgres local na porta `5435` | Banco exclusivo |
| `JWT_PUBLIC_KEY_LOCATION` | `publicKey.pem` | Chave pública EdDSA |
| `REGISTRY_URL` | `http://localhost:8081` | Registry |
| `AWS_REGION` / `AWS_ENDPOINT_OVERRIDE` | `us-east-1` / vazio (`%dev`: LocalStack) | SNS e SQS |
| `OS_EVENTS_TOPIC_ARN` | tópico do LocalStack | Saída |
| `OS_INBOUND_QUEUE_URL` | vazio | Fila de entrada (vazio desliga o consumo) |
| `OS_INBOUND_DLQ_URL` | vazio | Destino direto de mensagem inválida; vazio deixa a mensagem para a redrive policy |
| `OS_INBOUND_MAX_RECEIVE_COUNT` | `5` | Deve igualar o `maxReceiveCount` da fila |
| `OS_OUTBOX_RELAY_ENABLED`, `OS_SQS_CONSUMER_ENABLED` | `false` (`true` no ConfigMap) | Liga o relay e o consumidor |

O schema do banco é definido pelas migrations em `os-infrastructure/src/main/resources/db/migration` (V1 a V5).

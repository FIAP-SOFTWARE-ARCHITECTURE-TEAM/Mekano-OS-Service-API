# Ajustes necessários para integração com o Execution Service

**Serviço afetado:** `Mekano-OS-Service-API`
**Origem:** `Mekano-Execution-Service-API` (Sprint 0)
**Status:** ajustes **documentados**, ainda **não implementados** neste repositório.

---

## 1. Contexto

O **Execution Service** passa a ser a fachada operacional da execução da OS:

- admite a OS em `RECEBIDA` na fila de execução;
- conduz diagnóstico, pausa e reparo;
- solicita ao OS as transições de `StatusOS`;
- comunica a finalização por **evento SQS FIFO**.

O OS continua sendo o **dono do `StatusOS`** e do consumo de estoque no Supplies. Nenhum
banco é compartilhado; a integração é REST (comandos) + SQS (eventos).

Hoje o OS já:

- publica no SNS FIFO `os-events.fifo` com atributo `eventType`;
- consome `os-inbound.fifo` em `OsInboundSqsConsumer`;
- expõe `PUT /api/v1/os/{id}/iniciar-diagnostico`, `/finalizar-diagnostico`,
  `/iniciar-execucao` e `/finalizar-execucao`;
- consome peças no Supplies dentro de `finalizarExecucao`;
- possui outbox e `processed_events`.

Falta o essencial: **consumir `ExecucaoFinalizada`**. Sem isso, a finalização solicitada pelo
Execution nunca é aplicada e a OS permanece em `EM_EXECUCAO`.

---

## 2. Resumo dos ajustes

| # | Ajuste | Obrigatório | Impacto |
|---|---|---|---|
| A1 | Consumir `ExecucaoFinalizada` em `os-inbound.fifo` | **Sim** | Fecha o fluxo de execução |
| A2 | Corrigir transacionalidade do `OsInboundSqsConsumer` | **Sim** | Garante atomicidade do A1 |
| A3 | Publicar `statusNovo` como atributo SNS em `OsTransitioned` | Opcional | Menos tráfego e filtros melhores |
| A4 | Padronizar o caminho oficial do mecânico via Execution | Documental | Evita dupla transição |
| A5 | Testes do novo consumo | **Sim** | Evita regressão |
| A6 | Revisar porta do banco do Billing (`5435` → `5437`) | Sim (infra local) | Conflito com este serviço |

---

## 3. A1 — Consumir `ExecucaoFinalizada`

### 3.1 Contrato recebido

Fila: `os-inbound.fifo` (SQS FIFO)
`MessageGroupId = osUuid`
`MessageDeduplicationId = eventId`
Atributo: `eventType=ExecucaoFinalizada`

```json
{
  "eventId": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
  "eventType": "ExecucaoFinalizada",
  "version": "1.0",
  "osUuid": "77777777-7777-7777-7777-777777777777",
  "execucaoUuid": "88888888-8888-8888-8888-888888888888",
  "mecanicoUuid": "99999999-9999-9999-9999-999999999999",
  "observacao": "Serviço concluído, freio testado",
  "finalizadaEm": "2026-12-12T17:30:00",
  "occurredAt": "2026-12-12T17:30:00"
}
```

Schema completo:
`Mekano-Execution-Service-API/docs/events/schemas/ExecucaoFinalizada.json`.

### 3.2 Alteração necessária

`OsInboundEventPayload` (`os-infrastructure/.../event/OsInboundEventPayload.java`):

```java
@JsonIgnoreProperties(ignoreUnknown = true)
public record OsInboundEventPayload(
        UUID eventId,
        String eventType,
        UUID osUuid,
        UUID orcamentoUuid,
        String motivo,
        String observacao          // novo: usado por ExecucaoFinalizada
) {
}
```

`OsInboundSqsConsumer#processarMensagem` — adicionar o `case`:

```java
case "ExecucaoFinalizada" -> osService.finalizarExecucao(
        new FinalizarExecucaoCommand(
                payload.osUuid(),
                payload.observacao() != null ? payload.observacao() : payload.motivo()));
```

`FinalizarExecucaoCommand(UUID osUuid, String observacao)` já existe em
`os-domain/.../port/in/FinalizarExecucaoCommand.java` e `OrdemDeServicoService#finalizarExecucao`
já aplica a transição `EM_EXECUCAO → FINALIZADA` e dispara o consumo no Supplies.

### 3.3 Regras

- **Não** aceitar `ExecucaoFinalizada` em OS fora de `EM_EXECUCAO` — a transição de domínio já
  lança `422`; nesse caso a mensagem **não** deve ser deletada.
- Em erro de estoque (`409`/`503` do Supplies), **não** deletar a mensagem: o SQS reentrega e,
  após 5 recebimentos, envia para `os-inbound-dlq.fifo`.
- Só marcar `processedEvents.markProcessed(...)` **após** o sucesso da finalização.
- `execucaoUuid` e `mecanicoUuid` podem ser registrados na observação/histórico, se desejado,
  mas não são obrigatórios para a transição.

### 3.4 Fluxo resultante

```text
Execution  --ExecucaoFinalizada-->  os-inbound.fifo
OS consome  -> finalizarExecucao -> EM_EXECUCAO -> FINALIZADA
OS consome estoque no Supplies (idempotente)
OS publica OSFinalizada / OsTransitioned(FINALIZADA)
Execution confirma FINALIZADA
```

---

## 4. A2 — Corrigir transacionalidade do consumer

### 4.1 Problema

`OsInboundSqsConsumer#processarMensagem` está anotado com `@Transactional`, mas é chamado por
`this.processarMensagem(...)` dentro de `poll()`. A autoinvocação **não passa pelo proxy CDI**,
então o `@Transactional` não é aplicado. Hoje isso é mascarado porque cada operação de domínio
já tem sua própria transação, mas o A1 passa a depender de uma transação única
(finalização + `processed_events` + outbox).

### 4.2 Correção recomendada

Extrair o processamento transacional para um bean dedicado:

```java
@ApplicationScoped
public class OsInboundEventHandler {

    private final Instance<OrdemDeServicoServicePort> osService;
    private final ProcessedEventsPort processedEvents;

    // construtor...

    @Transactional
    public void handle(OsInboundEventPayload payload) {
        if (processedEvents.alreadyProcessed(payload.eventId())) {
            return;
        }
        OrdemDeServicoServicePort service = osService.get();
        switch (payload.eventType()) {
            case "OrcamentoAprovado" -> service.registrarAprovacaoOrcamento(payload.osUuid(), payload.orcamentoUuid());
            case "OrcamentoReprovado", "OrcamentoExpirado" -> service.cancelarPorOrcamento(
                    payload.osUuid(),
                    payload.motivo() != null ? payload.motivo() : payload.eventType());
            case "PagamentoConfirmado" -> service.liberarEntregaPorPagamento(payload.osUuid());
            case "ExecucaoFinalizada" -> service.finalizarExecucao(
                    new FinalizarExecucaoCommand(payload.osUuid(), payload.observacao()));
            default -> Log.debugf("Evento ignorado pelo serviço de OS: %s", payload.eventType());
        }
        processedEvents.markProcessed(payload.eventId(), payload.eventType());
    }
}
```

E no consumer, chamar `handler.handle(payload)` (bean injetado). Alternativa: injetar
`@Inject OsInboundSqsConsumer self` e chamar `self.processarMensagem(...)` — funciona, mas o bean
extra é mais claro e testável.

### 4.3 Consequência

- A finalização e o `markProcessed` ficam atômicos.
- Em erro, nada é persistido e a mensagem é reentregue.

---

## 5. A3 — `statusNovo` como atributo SNS (opcional)

Hoje `OsTransitioned` só leva o atributo `eventType`. O Execution precisa desserializar o corpo
e filtrar `statusNovo` em memória.

Melhoria opcional no publisher do OS:

- adicionar `statusNovo` como atributo SNS (`DataType=String`);
- no Execution, refinar a filter policy da assinatura.

Não é obrigatório. Se feito, versionar a filter policy em `docs/` do OS e do Execution.

---

## 6. A4 — Caminho oficial do mecânico

- Manter os endpoints REST atuais (`iniciar-diagnostico`, `finalizar-diagnostico`,
  `iniciar-execucao`, `finalizar-execucao`).
- Documentar que, a partir do Execution, o caminho oficial do mecânico é:

```text
POST /api/v1/execucoes/{osUuid}/iniciar-diagnostico
POST /api/v1/execucoes/{osUuid}/finalizar-diagnostico
POST /api/v1/execucoes/{osUuid}/iniciar-reparo
POST /api/v1/execucoes/{osUuid}/finalizar
```

- A UI/atendimento deve evitar chamar os endpoints do OS diretamente enquanto o Execution
  estiver ativo, para não gerar transições duplicadas.
- **Não** criar endpoint `/internal` nesta fase. O Execution usa os endpoints atuais.
- Autenticação de serviço (token `service:execution`) fica como **TODO** — não implementar agora.

---

## 7. A5 — Testes a adicionar no OS

| Teste | Verificação |
|---|---|
| `processarMensagem` com `ExecucaoFinalizada` | OS vai para `FINALIZADA`; estoque consumido uma vez |
| eventId repetido | segunda execução não altera estado |
| OS fora de `EM_EXECUCAO` | erro e mensagem **não** deletada |
| Supplies indisponível | exceção propagada; evento não marcado como processado |
| rollout: `processarMensagem` dentro de transação | rollback em falha de estoque |

Referência de testes existentes: `OutboxAndConsumerTest` e `OrdemDeServicoServiceTest`.

---

## 8. A6 — Banco do Billing

O Billing está configurado na porta `5435`, a mesma do PostgreSQL do OS. Recomenda-se mover o
Billing para `5437` (ver documento equivalente no repositório do Billing). O OS não precisa de
alteração de código; apenas garantir que o Compose local não colida.

---

## 9. O que **não** muda no OS

- Nenhuma migração de banco é necessária (usa `processed_events` existente).
- Nenhum endpoint novo é obrigatório.
- O OS continua consumindo peças no Supplies (o Execution **não** chama o Supplies).
- O `StatusOS` continua sem `PAUSADA`; a pausa é local no Execution.
- O OS continua dono de `OrdemDeServicoCriada`, `OsTransitioned`, `OSExecucaoIniciada`,
  `OSFinalizada` e `OSCancelada`.

---

## 10. Checklist de aceite

- [ ] `OsInboundEventPayload` aceita `observacao` (e ignora campos desconhecidos).
- [ ] `case "ExecucaoFinalizada"` implementado e coberto por teste.
- [ ] `@Transactional` efetivo (bean separado ou `self`).
- [ ] Falha de estoque não deleta a mensagem e não marca `processed_events`.
- [ ] Evento duplicado é idempotente.
- [ ] `os-inbound.fifo` continua FIFO com DLQ (`maxReceiveCount=5`).
- [ ] Fluxo E2E Execution → OS validado em LocalStack.
- [ ] `./mvnw -B verify` verde.

# Contratos de Eventos — Mekano OS Service

Documento de referência para os times consumidores (**Orçamento**, **Pagamento**, **Auditoria**, **WhatsApp** e **Estoque/Monolito**) e produtores (**Orçamento**, **Pagamento**).

## 1. Topologia SNS + SQS

- **Tópico produtor (OS):** `os-events.fifo` (`FifoTopic=true`, `ContentBasedDeduplication=true`; o relay sempre envia o id explícito)
  - `MessageGroupId`: `osUuid` (garante ordem estrita por Ordem de Serviço)
  - `MessageDeduplicationId`: `eventId` (UUID gerado na origem)
  - `MessageAttributes.eventType` (`String`): nome do evento (para *SNS FilterPolicy* nas assinaturas)
- **Fila consumidora (OS):** `os-inbound.fifo` (com DLQ `os-inbound-dlq.fifo`, `maxReceiveCount = 5`)
  - Aceita tanto entrega direta SQS quanto envelope SNS (`{"Message": "..."}`).
- **Entrega:** *at-least-once*. Todos os consumidores **devem** ser idempotentes usando `eventId` (ex.: tabela `processed_events`).

## 2. Envelope comum (JSON)

Todo evento publicado no tópico `os-events.fifo` carrega estes campos na raiz do JSON:

| Campo | Tipo | Obrigatório | Descrição |
|---|---|---|---|
| `eventId` | `string` (UUID) | Sim | Identificador único do evento (chave de idempotência) |
| `eventType` | `string` | Sim | Nome do evento (mesmo valor do atributo `eventType` no SNS) |
| `version` | `string` | Sim | Versão do schema (`"1.0"`) |
| `osUuid` | `string` (UUID) | Sim | Identificador da Ordem de Serviço (`MessageGroupId`) |
| `occurredAt` | `string` | Sim | Instante de geração em UTC no formato `YYYY-MM-DDTHH:mm:ssZ` |

## 3. Eventos publicados pela OS (`os-events.fifo`)

| `eventType` | Quando ocorre | Principais consumidores | Schema |
|---|---|---|---|
| `OrdemDeServicoCriada` | Criação da OS (`RECEBIDA`) | Auditoria | [OrdemDeServicoCriada.json](schemas/OrdemDeServicoCriada.json) |
| `DiagnosticoFinalizado` | Fim do diagnóstico (`AGUARDANDO_APROVACAO`) | Orçamento, Auditoria | [DiagnosticoFinalizado.json](schemas/DiagnosticoFinalizado.json) |
| `OSExecucaoIniciada` | Mecânico inicia execução (`EM_EXECUCAO`) | Auditoria | [OSExecucaoIniciada.json](schemas/OSExecucaoIniciada.json) |
| `OSFinalizada` | Fim da execução (`FINALIZADA`) | Pagamento, Estoque, WhatsApp, Auditoria | [OSFinalizada.json](schemas/OSFinalizada.json) |
| `OSCancelada` | Cancelamento manual ou por orçamento (`CANCELADA`) | Estoque (liberar reserva), WhatsApp, Auditoria | [OSCancelada.json](schemas/OSCancelada.json) |
| `OSEntregue` | Retirada do veículo (`ENTREGUE`) | Auditoria | [OSEntregue.json](schemas/OSEntregue.json) |
| `OsTransitioned` | Toda mudança de status (com `usuarioId` e `perfil`) | Auditoria | [OsTransitioned.json](schemas/OsTransitioned.json) |
| `ReservaPecasSolicitada` | OS consome `OrcamentoAprovado` (inicial ou adendo) e há peças — **nome proposto** | Supplies | [ReservaPecasSolicitada.json](schemas/ReservaPecasSolicitada.json) |
| `RefazerOrcamentoSolicitado` | OS compensa `ReservaPecasRecusada` (RN-043) — **nome proposto** | Billing | [RefazerOrcamentoSolicitado.json](schemas/RefazerOrcamentoSolicitado.json) |

### Exemplo — `DiagnosticoFinalizado`

```json
{
  "eventId": "3f9a1c2e-7b1a-4b6b-9c3d-111111111111",
  "eventType": "DiagnosticoFinalizado",
  "version": "1.0",
  "osUuid": "40142774-ba9a-4088-8955-2b1b104cea4d",
  "clienteUuid": "8d4c2b10-0000-4000-8000-000000000001",
  "descricao": "Troca de pastilhas e alinhamento",
  "itens": [
    {
      "referenciaUuid": "9a1b2c3d-0000-4000-8000-000000000002",
      "tipo": "PECA",
      "descricao": "Pastilha de freio",
      "valorUnitario": 120.00,
      "quantidade": 2
    }
  ],
  "valorTotal": 240.00,
  "occurredAt": "2026-11-29T17:30:00Z"
}
```

## 4. Eventos consumidos pela OS (`os-inbound.fifo`)

Schema: [OsInboundEvent.json](schemas/OsInboundEvent.json). Saga coreografada (RN-049): a OS não chama mais o Supplies por REST.

| `eventType` | Produtor | Campos | Efeito na OS |
|---|---|---|---|
| `OrcamentoGerado` | Billing | `orcamentoUuid`, `tipo` (INICIAL/ADENDO), `substituiOrcamentoUuid`, `itens` | Inicial: grava o orçamento vigente. Adendo: guarda os itens pendentes (fora do escopo) |
| `OrcamentoAprovado` | Billing | `orcamentoUuid`, `tipo` | Inicial: `AGUARDANDO_APROVACAO` → `AGUARDANDO_EXECUCAO`. Adendo: itens entram no escopo. Publica `ReservaPecasSolicitada` |
| `OrcamentoReprovado` / `OrcamentoExpirado` | Billing | `orcamentoUuid`, `tipo`, `motivo` | Inicial: cancela a OS. Adendo: descarta os itens pendentes |
| `PagamentoConfirmado` | Billing | `entregaLiberada` (ausente = true) | Aplica `LIBERADA_PARA_ENTREGA` ou `NAO_LIBERADA`; não muda o status da OS |
| `PagamentoEstornado` | Billing | — | Volta a entrega para `NAO_LIBERADA` |
| `CobrancaFalhou` | Billing | — | `FINALIZADA` volta ao status anterior (RN-014) |
| `ExecucaoFinalizada` | Execution | `finalizadaEm`, `observacao` | `EM_EXECUCAO` → `FINALIZADA`; publica `OSFinalizada` |
| `ReservaPecasRecusada` | Supplies | `orcamentoUuid`, `tipo`, `itens` | Inicial: volta a `AGUARDANDO_APROVACAO`. Adendo: itens voltam a pendentes. Publica `RefazerOrcamentoSolicitado` |

> Tipo desconhecido é ignorado e registrado. Mensagem inválida (JSON ilegível, `eventId` ou `osUuid` ausentes, ou item de adendo incompleto) vai direto à DLQ, sem reentrega. Evento fora do estado esperado da OS é ignorado com `WARN`. Falha de processamento é reentregue até `maxReceiveCount = 5`.

### Observabilidade (RN-048)

- Métrica `os_eventos_falha_definitiva_total` (tags `origem=outbox|dlq`): evento da outbox que esgotou 10 tentativas, ou mensagem que esgotou as entregas.
- Métrica `os_eventos_mensagem_invalida_total`: mensagem enviada direto à DLQ.
- **Alerta do Grafana (a criar no repositório de observabilidade, fora deste):** `os_eventos_falha_definitiva_total > 0`.

## 5. Política de evolução

- Mudanças **compatíveis** (novo campo opcional): mantêm `version = "1.0"`. Consumidores devem ignorar campos desconhecidos (`@JsonIgnoreProperties(ignoreUnknown = true)`).
- Mudanças **incompatíveis** (remoção/renomeação de campo ou mudança de tipo): incrementam `version` (ex.: `"2.0"`).

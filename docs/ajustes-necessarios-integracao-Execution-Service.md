# Integração com o Execution Service

**Status:** ajustes do lado OS implementados. Este documento substitui a proposta anterior (consumo de estoque pela OS e endpoint `finalizar-execucao`, ambos removidos).

## 1. Divisão de responsabilidades

O Execution conduz a fila, o diagnóstico, a pausa e o reparo. A OS é a dona do `StatusOS`. Comandos vão por REST e a finalização por evento. A OS não chama o Supplies: a reserva e a baixa de peças reagem a eventos (Saga coreografada, RN-049).

## 2. O que o OS oferece

| Contrato | Detalhe |
|---|---|
| `GET /api/v1/os/{uuid}/status` | Autenticado, perfil `service:execution` |
| `PUT /api/v1/os/{uuid}/iniciar-diagnostico`, `finalizar-diagnostico`, `iniciar-execucao` | Perfil `service:execution` ou `mecanico` |
| Consumo de `ExecucaoFinalizada` em `os-inbound.fifo` | `eventId`, `osUuid`, `finalizadaEm?`, `observacao?`; `EM_EXECUCAO` → `FINALIZADA` e publica `OSFinalizada` |

- `finalizarExecucao` por REST não existe.
- A data de finalização é a do relógio da OS (UTC).
- `ExecucaoFinalizada` repetido não tem efeito; em OS fora de `EM_EXECUCAO` é ignorado com `WARN` e não vai à DLQ.

## 3. Pendência no Execution

`GET /api/v1/os/{uuid}/status` passou a responder `uuid` no lugar de `id` (e inclui `criadoEm`, `atualizadoEm`). O `OsStatusResponse(UUID id, String status)` do Execution usa só `status`, então segue funcionando; renomear o componente para `uuid` evita um campo sempre nulo.

Referência dos contratos: [`API_E_EVENTOS.md`](API_E_EVENTOS.md).

package com.fiap.mekano.os.infrastructure.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.jboss.logging.MDC;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class RastreamentoTest {

    private static final String TRACE = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String TRACEPARENT = "00-" + TRACE + "-00f067aa0ba902b7-01";

    @AfterEach
    void limpar() {
        MDC.remove(Rastreamento.MDC_CORRELACAO);
    }

    @Test
    void publicarMantemOTraceGuardadoNoOutboxEACorrelacao() {
        Map<String, String> enviados = new HashMap<>();

        Rastreamento.publicar("os-events", TRACEPARENT, "corr-1", enviados::putAll);

        assertTrue(enviados.get(Rastreamento.ATRIBUTO_TRACEPARENT).contains(TRACE));
        assertEquals("corr-1", enviados.get(Rastreamento.ATRIBUTO_CORRELACAO));
        assertNull(Rastreamento.correlacaoAtual());
    }

    @Test
    void publicarSemContextoNaoInventaAtributos() {
        Map<String, String> enviados = new HashMap<>();

        Rastreamento.publicar("os-events", null, "valor com espaco", enviados::putAll);

        assertTrue(enviados.isEmpty());
    }

    @Test
    void consumirRestauraOTraceEACorrelacaoDosAtributosDoSqs() {
        String[] visto = Rastreamento.consumir("fila",
                Map.of(Rastreamento.ATRIBUTO_TRACEPARENT, TRACEPARENT,
                        Rastreamento.ATRIBUTO_CORRELACAO, "corr-2"),
                "{}", "msg-1",
                () -> new String[] {Rastreamento.traceparentAtual(), Rastreamento.correlacaoAtual()});

        assertTrue(visto[0].contains(TRACE));
        assertEquals("corr-2", visto[1]);
        assertNull(Rastreamento.correlacaoAtual());
    }

    @Test
    void consumirLeOsAtributosDoEnvelopeSns() {
        String corpo = "{\"MessageAttributes\":{\"X-Correlation-Id\":{\"Value\":\"corr-3\"},"
                + "\"traceparent\":{\"Value\":\"" + TRACEPARENT + "\"}}}";

        String visto = Rastreamento.consumir("fila", Map.of(), corpo, "msg-1", Rastreamento::correlacaoAtual);

        assertEquals("corr-3", visto);
    }

    @Test
    void consumirUsaOIdDaMensagemQuandoNaoHaCorrelacaoEDevolveAAnterior() {
        MDC.put(Rastreamento.MDC_CORRELACAO, "anterior");

        String visto = Rastreamento.consumir("fila", Map.of(), "MessageAttributes {nao-json", "msg-9",
                Rastreamento::correlacaoAtual);

        assertEquals("msg-9", visto);
        assertEquals("anterior", Rastreamento.correlacaoAtual());
    }

    @Test
    void falhaDoTratamentoEhPropagada() {
        assertNotNull(assertThrows(IllegalStateException.class, () -> Rastreamento.consumir("fila", Map.of(),
                null, null, () -> {
                    throw new IllegalStateException("falhou");
                })));
    }
}

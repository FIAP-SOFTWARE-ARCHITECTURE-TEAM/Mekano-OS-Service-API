package com.fiap.mekano.os.infrastructure.event;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.enterprise.context.ApplicationScoped;

/**
 * Métricas de mensageria da OS (RN-048): falha definitiva de processamento e mensagens inválidas.
 * O alerta do Grafana dispara em {@code os_eventos_falha_definitiva_total > 0} (ver docs/events/README.md).
 */
@ApplicationScoped
public class EventosMetricas {

    public static final String FALHA_DEFINITIVA = "os.eventos.falha.definitiva";
    public static final String MENSAGEM_INVALIDA = "os.eventos.mensagem.invalida";

    private final MeterRegistry registry;

    public EventosMetricas(MeterRegistry registry) {
        this.registry = registry;
    }

    /** Origem {@code outbox}: evento esgotou as tentativas e virou {@code FAILED}. */
    public void falhaDefinitivaOutbox() {
        contar(FALHA_DEFINITIVA, "origem", "outbox");
    }

    /** Origem {@code dlq}: mensagem válida esgotou as entregas e segue para a DLQ. */
    public void falhaDefinitivaDlq() {
        contar(FALHA_DEFINITIVA, "origem", "dlq");
    }

    /** Mensagem ilegível ou incompleta enviada direto à DLQ (RN-047). */
    public void mensagemInvalida() {
        contar(MENSAGEM_INVALIDA, "origem", "inbound");
    }

    private void contar(String nome, String tag, String valor) {
        Counter.builder(nome).tag(tag, valor).register(registry).increment();
    }
}

package com.fiap.mekano.os.domain.event;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.fiap.mekano.os.domain.model.TipoOrcamento;

/**
 * Pedido de reserva de peças (nome proposto, API_CONTRACTS §6.2). Publicado quando a OS consome
 * {@code OrcamentoAprovado} (inicial ou adendo). Consumido pelo Supplies, que reserva de forma
 * atômica ou responde com {@code ReservaPecasRecusada}. Só peças; a OS não chama mais o Supplies.
 */
public record ReservaPecasSolicitadaEvent(
        UUID eventId,
        UUID osUuid,
        UUID orcamentoUuid,
        TipoOrcamento tipo,
        List<PecaReserva> itens,
        LocalDateTime occurredAt
) implements OsDomainEvent {

    public record PecaReserva(UUID pecaUuid, long quantidade) {
        public PecaReserva {
            Objects.requireNonNull(pecaUuid, "pecaUuid é obrigatório");
        }
    }

    public ReservaPecasSolicitadaEvent {
        Objects.requireNonNull(eventId, "eventId é obrigatório");
        Objects.requireNonNull(osUuid, "osUuid é obrigatório");
        Objects.requireNonNull(orcamentoUuid, "orcamentoUuid é obrigatório");
        Objects.requireNonNull(tipo, "tipo é obrigatório");
        Objects.requireNonNull(occurredAt, "occurredAt é obrigatório");
        itens = itens == null ? List.of() : List.copyOf(itens);
    }

    public static ReservaPecasSolicitadaEvent of(UUID osUuid, UUID orcamentoUuid, TipoOrcamento tipo,
                                                 List<PecaReserva> itens) {
        return new ReservaPecasSolicitadaEvent(
                UUID.randomUUID(), osUuid, orcamentoUuid, tipo, itens, OsDomainEvent.agoraUtc());
    }

    @Override
    public String eventType() {
        return "ReservaPecasSolicitada";
    }
}

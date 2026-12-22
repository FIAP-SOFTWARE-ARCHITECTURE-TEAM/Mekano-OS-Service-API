package com.fiap.mekano.os.domain.event;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.fiap.mekano.os.domain.model.TipoOrcamento;

/**
 * Pedido de novo orçamento (nome proposto, CR-004, RN-043). Publicado quando a OS aplica a
 * compensação de {@code ReservaPecasRecusada}. O Billing cancela o orçamento aprovado e gera outro
 * (inicial) ou devolve o adendo a pendente (adendo).
 */
public record RefazerOrcamentoSolicitadoEvent(
        UUID eventId,
        UUID osUuid,
        UUID orcamentoUuid,
        TipoOrcamento tipo,
        List<ItemRecusado> itens,
        LocalDateTime occurredAt
) implements OsDomainEvent {

    public record ItemRecusado(UUID pecaUuid, String motivo) {
        public ItemRecusado {
            Objects.requireNonNull(pecaUuid, "pecaUuid é obrigatório");
        }
    }

    public RefazerOrcamentoSolicitadoEvent {
        Objects.requireNonNull(eventId, "eventId é obrigatório");
        Objects.requireNonNull(osUuid, "osUuid é obrigatório");
        Objects.requireNonNull(orcamentoUuid, "orcamentoUuid é obrigatório");
        Objects.requireNonNull(tipo, "tipo é obrigatório");
        Objects.requireNonNull(occurredAt, "occurredAt é obrigatório");
        itens = itens == null ? List.of() : List.copyOf(itens);
    }

    public static RefazerOrcamentoSolicitadoEvent of(UUID osUuid, UUID orcamentoUuid, TipoOrcamento tipo,
                                                     List<ItemRecusado> itens) {
        return new RefazerOrcamentoSolicitadoEvent(
                UUID.randomUUID(), osUuid, orcamentoUuid, tipo, itens, OsDomainEvent.agoraUtc());
    }

    @Override
    public String eventType() {
        return "RefazerOrcamentoSolicitado";
    }
}

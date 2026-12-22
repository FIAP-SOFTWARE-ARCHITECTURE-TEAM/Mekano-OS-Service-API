package com.fiap.mekano.os.domain.event;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

import com.fiap.mekano.os.domain.model.Ator;
import com.fiap.mekano.os.domain.model.StatusOS;

/**
 * Evento de toda mudança de status da OS, inclusive as compensações (RN-014, RN-043).
 * Consumido por Execution (reconcilia status) e Supplies (desfaz a baixa na volta de
 * {@code FINALIZADA} para {@code EM_EXECUCAO}). Carrega autor e perfil da mudança (RN-006).
 */
public record OsTransitionedEvent(
        UUID eventId,
        UUID osUuid,
        StatusOS statusAnterior,
        StatusOS statusNovo,
        String observacao,
        String usuarioId,
        String perfil,
        LocalDateTime occurredAt
) implements OsDomainEvent {

    public OsTransitionedEvent {
        Objects.requireNonNull(eventId, "eventId é obrigatório");
        Objects.requireNonNull(osUuid, "osUuid é obrigatório");
        Objects.requireNonNull(statusNovo, "statusNovo é obrigatório");
        Objects.requireNonNull(usuarioId, "usuarioId é obrigatório");
        Objects.requireNonNull(perfil, "perfil é obrigatório");
        Objects.requireNonNull(occurredAt, "occurredAt é obrigatório");
    }

    public static OsTransitionedEvent of(UUID osUuid, StatusOS statusAnterior, StatusOS statusNovo,
                                         String observacao, Ator ator) {
        return new OsTransitionedEvent(
                UUID.randomUUID(), osUuid, statusAnterior, statusNovo, observacao,
                ator.usuarioId(), ator.perfil(), OsDomainEvent.agoraUtc());
    }

    @Override
    public String eventType() {
        return "OsTransitioned";
    }
}

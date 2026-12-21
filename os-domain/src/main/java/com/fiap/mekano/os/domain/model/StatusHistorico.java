package com.fiap.mekano.os.domain.model;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Linha imutável do histórico de status da OS (RN-006, tabela {@code os_status_historico}).
 * {@code statusAnterior} é nulo na criação e também serve à compensação da RN-014.
 */
public record StatusHistorico(
        UUID osUuid,
        StatusOS statusAnterior,
        StatusOS statusNovo,
        String usuarioId,
        String perfil,
        LocalDateTime ocorridoEm,
        UUID eventId,
        String observacao
) {
    private static final int LIMITE_OBSERVACAO = 255;

    public StatusHistorico {
        Objects.requireNonNull(osUuid, "osUuid é obrigatório");
        Objects.requireNonNull(statusNovo, "statusNovo é obrigatório");
        Objects.requireNonNull(usuarioId, "usuarioId é obrigatório");
        Objects.requireNonNull(perfil, "perfil é obrigatório");
        Objects.requireNonNull(ocorridoEm, "ocorridoEm é obrigatório");
        if (observacao != null && observacao.length() > LIMITE_OBSERVACAO) {
            observacao = observacao.substring(0, LIMITE_OBSERVACAO);
        }
    }
}

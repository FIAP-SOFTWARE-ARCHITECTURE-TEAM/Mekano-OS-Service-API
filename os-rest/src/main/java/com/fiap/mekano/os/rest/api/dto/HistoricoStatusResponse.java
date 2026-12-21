package com.fiap.mekano.os.rest.api.dto;

import java.time.Instant;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** Linha do histórico de status da OS (RN-006). {@code ocorridoEm} em UTC. */
@Schema(description = "Mudança de status da OS com autor e perfil")
public record HistoricoStatusResponse(
        String statusAnterior,
        String statusNovo,
        String usuarioId,
        String perfil,
        Instant ocorridoEm,
        String observacao
) {
}

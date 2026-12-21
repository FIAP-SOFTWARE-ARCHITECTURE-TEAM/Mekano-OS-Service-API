package com.fiap.mekano.os.rest.api.dto;

import java.time.Instant;
import java.util.UUID;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(description = "Consulta pública resumida de status da OS")
public record OrdemDeServicoStatusResponse(
        UUID uuid,
        String status,
        String statusEntrega,
        Instant criadoEm,
        Instant atualizadoEm
) {
}

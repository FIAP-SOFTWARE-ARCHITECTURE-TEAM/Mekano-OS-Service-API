package com.fiap.mekano.os.rest.api.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** Resposta de {@code GET /internal/os/nao-encerradas} (RN-031): há OS fora de Entregue e Cancelada? */
@Schema(description = "Existência e total de OS não encerradas")
public record NaoEncerradasResponse(boolean existe, long total) {
}

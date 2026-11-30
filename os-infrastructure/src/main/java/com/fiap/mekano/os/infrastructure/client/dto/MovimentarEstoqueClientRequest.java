package com.fiap.mekano.os.infrastructure.client.dto;

import java.util.UUID;

/** Request para {@code POST /api/v4/internal/estoque/movimentos} no Mekano-Supplies. */
public record MovimentarEstoqueClientRequest(
        UUID pecaUuid,
        String tipo,
        Long quantidade,
        String origem,
        UUID referenciaUuid,
        String idempotencyKey
) {
}

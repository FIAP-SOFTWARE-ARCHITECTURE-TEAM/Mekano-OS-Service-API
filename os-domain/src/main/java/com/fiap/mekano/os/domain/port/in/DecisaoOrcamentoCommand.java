package com.fiap.mekano.os.domain.port.in;

import java.util.UUID;

import com.fiap.mekano.os.domain.model.TipoOrcamento;

/** Eventos {@code OrcamentoAprovado}, {@code OrcamentoReprovado} (com motivo opcional) e {@code OrcamentoExpirado}. */
public record DecisaoOrcamentoCommand(
        UUID eventId,
        UUID osUuid,
        UUID orcamentoUuid,
        TipoOrcamento tipo,
        String motivo) {
}

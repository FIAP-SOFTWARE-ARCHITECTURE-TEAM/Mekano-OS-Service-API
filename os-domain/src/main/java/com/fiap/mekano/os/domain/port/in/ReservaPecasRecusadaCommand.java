package com.fiap.mekano.os.domain.port.in;

import java.util.List;
import java.util.UUID;

import com.fiap.mekano.os.domain.model.TipoOrcamento;

/** Evento {@code ReservaPecasRecusada} do Supplies (nome proposto, RN-043). */
public record ReservaPecasRecusadaCommand(
        UUID eventId,
        UUID osUuid,
        UUID orcamentoUuid,
        TipoOrcamento tipo,
        List<ItemRecusado> itens) {

    /** Peça recusada e o motivo informado pelo Supplies. */
    public record ItemRecusado(UUID pecaUuid, String motivo) {
    }

    public ReservaPecasRecusadaCommand {
        itens = itens == null ? List.of() : List.copyOf(itens);
    }
}

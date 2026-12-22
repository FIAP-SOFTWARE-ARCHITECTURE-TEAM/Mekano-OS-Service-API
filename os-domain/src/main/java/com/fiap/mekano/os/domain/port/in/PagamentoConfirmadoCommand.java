package com.fiap.mekano.os.domain.port.in;

import java.util.UUID;

/** Evento {@code PagamentoConfirmado}: {@code entregaLiberada} é decidido pelo Billing (RN-059). */
public record PagamentoConfirmadoCommand(UUID eventId, UUID osUuid, boolean entregaLiberada) {
}

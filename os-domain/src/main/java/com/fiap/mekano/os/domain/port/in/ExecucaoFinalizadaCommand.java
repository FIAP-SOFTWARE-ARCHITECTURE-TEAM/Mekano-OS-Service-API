package com.fiap.mekano.os.domain.port.in;

import java.time.LocalDateTime;
import java.util.UUID;

/** Evento {@code ExecucaoFinalizada} do Execution (RN-007, RN-008). */
public record ExecucaoFinalizadaCommand(
        UUID eventId,
        UUID osUuid,
        LocalDateTime finalizadaEm,
        String observacao) {
}

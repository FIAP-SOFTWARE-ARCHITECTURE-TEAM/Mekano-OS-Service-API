package com.fiap.mekano.os.domain.port.in;

import java.util.UUID;

/** Evento sem dados além da identidade ({@code PagamentoEstornado}, {@code CobrancaFalhou}). */
public record EventoOsCommand(UUID eventId, UUID osUuid) {
}

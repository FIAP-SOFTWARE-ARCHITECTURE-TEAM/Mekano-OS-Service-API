package com.fiap.mekano.os.domain.port.out;

import java.util.UUID;

/**
 * Integração com o serviço de estoque (Mekano-Supplies) para reserva, consumo e liberação de peças.
 * As operações devem ser idempotentes usando {@code osUuid} + {@code pecaUuid}.
 */
public interface EstoquePort {

    void reservarPeca(UUID osUuid, UUID pecaUuid, long quantidade);

    void consumirPeca(UUID osUuid, UUID pecaUuid, long quantidade);

    void liberarReservaPeca(UUID osUuid, UUID pecaUuid, long quantidade);
}

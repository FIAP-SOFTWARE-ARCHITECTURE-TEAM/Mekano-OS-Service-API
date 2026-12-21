package com.fiap.mekano.os.domain.model;

import java.util.Map;
import java.util.Set;

/**
 * Situação da entrega do veículo. O Billing decide e informa a liberação em
 * {@code PagamentoConfirmado.entregaLiberada}; a OS só aplica (RN-022, RN-059). O estorno volta a
 * {@code NAO_LIBERADA} enquanto o veículo não foi entregue (RN-026).
 */
public enum StatusEntrega {

    NAO_LIBERADA,
    LIBERADA_PARA_ENTREGA,
    ENTREGUE;

    private static final Map<StatusEntrega, Set<StatusEntrega>> TRANSICOES = Map.of(
            NAO_LIBERADA, Set.of(LIBERADA_PARA_ENTREGA, ENTREGUE),
            LIBERADA_PARA_ENTREGA, Set.of(NAO_LIBERADA, ENTREGUE),
            ENTREGUE, Set.of()
    );

    public boolean podeTransicionarPara(StatusEntrega destino) {
        return TRANSICOES.getOrDefault(this, Set.of()).contains(destino);
    }
}

package com.fiap.mekano.os.domain.port.in;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import com.fiap.mekano.os.domain.model.TipoItemOs;
import com.fiap.mekano.os.domain.model.TipoOrcamento;

/**
 * Evento {@code OrcamentoGerado} (RN-012): orçamento criado pelo diagnóstico, adendo emitido ou orçamento
 * refeito (com {@code substituiOrcamentoUuid}, proposto). {@code itens} só importa no adendo.
 */
public record OrcamentoGeradoCommand(
        UUID eventId,
        UUID osUuid,
        UUID orcamentoUuid,
        TipoOrcamento tipo,
        UUID substituiOrcamentoUuid,
        List<ItemOrcamento> itens) {

    /** Item do orçamento, no mesmo formato dos itens de {@code DiagnosticoFinalizado}. */
    public record ItemOrcamento(
            UUID referenciaUuid,
            TipoItemOs tipo,
            String descricao,
            BigDecimal valorUnitario,
            Long quantidade) {
    }

    public OrcamentoGeradoCommand {
        itens = itens == null ? List.of() : List.copyOf(itens);
    }
}

package com.fiap.mekano.os.domain.port.in;

import java.util.List;

import com.fiap.mekano.os.domain.model.OrdemDeServico;
import com.fiap.mekano.os.domain.model.StatusHistorico;

/** Detalhamento da OS (RN-012): a OS com itens, orçamento, entrega e o histórico de status (RN-006). */
public record OrdemDeServicoDetalhe(OrdemDeServico os, List<StatusHistorico> historico) {
}

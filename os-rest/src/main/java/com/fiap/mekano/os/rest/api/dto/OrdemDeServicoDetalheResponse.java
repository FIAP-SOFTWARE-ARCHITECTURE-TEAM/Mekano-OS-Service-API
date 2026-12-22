package com.fiap.mekano.os.rest.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** Detalhamento da OS (RN-012): OS, itens, orçamento, situação da entrega e histórico de status. */
@Schema(description = "Detalhamento da OS com itens, orçamento, entrega e histórico de status")
public record OrdemDeServicoDetalheResponse(
        UUID uuid,
        UUID clienteUuid,
        UUID veiculoUuid,
        String descricaoProblema,
        String status,
        String statusEntrega,
        String motivoCancelamento,
        UUID orcamentoUuid,
        Instant dataAprovacao,
        UUID mecanicoUuid,
        Instant execucaoIniciadaEm,
        Instant execucaoFinalizadaEm,
        String observacaoExecucao,
        Instant entregueEm,
        String recebidoPor,
        Instant criadoEm,
        Instant atualizadoEm,
        BigDecimal valorTotalItens,
        List<ItemOsResponse> itens,
        List<HistoricoStatusResponse> historico
) {
}

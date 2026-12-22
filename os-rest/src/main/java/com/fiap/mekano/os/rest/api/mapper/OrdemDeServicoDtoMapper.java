package com.fiap.mekano.os.rest.api.mapper;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.mapstruct.Mapper;

import com.fiap.mekano.os.domain.model.ItemOs;
import com.fiap.mekano.os.domain.model.OrdemDeServico;
import com.fiap.mekano.os.domain.port.in.CreateItemOsCommand;
import com.fiap.mekano.os.domain.port.in.CreateOrdemDeServicoCommand;
import com.fiap.mekano.os.domain.port.in.OrdemDeServicoDetalhe;
import com.fiap.mekano.os.domain.model.StatusHistorico;
import com.fiap.mekano.os.rest.api.dto.CreateItemOsRequest;
import com.fiap.mekano.os.rest.api.dto.CreateOrdemDeServicoRequest;
import com.fiap.mekano.os.rest.api.dto.ItemOsResponse;
import com.fiap.mekano.os.rest.api.dto.HistoricoStatusResponse;
import com.fiap.mekano.os.rest.api.dto.OrdemDeServicoDetalheResponse;
import com.fiap.mekano.os.rest.api.dto.OrdemDeServicoResponse;
import com.fiap.mekano.os.rest.api.dto.OrdemDeServicoStatusResponse;

/** Mapper CDI entre DTOs REST e modelos/comandos do domínio. */
@Mapper(componentModel = "cdi")
public interface OrdemDeServicoDtoMapper {

    default CreateOrdemDeServicoCommand toCommand(CreateOrdemDeServicoRequest request) {
        return new CreateOrdemDeServicoCommand(
                request.getClienteUuid(),
                request.getVeiculoUuid(),
                request.getDescricaoProblema(),
                toItemCommands(request.getItens()));
    }

    default List<CreateItemOsCommand> toItemCommands(List<CreateItemOsRequest> itens) {
        if (itens == null || itens.isEmpty()) {
            return List.of();
        }
        return itens.stream()
                .map(i -> new CreateItemOsCommand(
                        i.getReferenciaUuid(),
                        i.getTipo(),
                        i.getQuantidade() != null ? i.getQuantidade() : 1L))
                .toList();
    }

    default OrdemDeServicoResponse toResponse(OrdemDeServico os) {
        if (os == null) {
            return null;
        }
        List<ItemOsResponse> itens = os.getItens().stream().map(this::toItemResponse).toList();
        return new OrdemDeServicoResponse(
                os.getId(),
                os.getClienteUuid(),
                os.getVeiculoUuid(),
                os.getDescricaoProblema(),
                os.getStatus().name(),
                os.getStatusEntrega().name(),
                os.getMotivoCancelamento(),
                os.getOrcamentoUuid(),
                utc(os.getDataAprovacao()),
                os.getMecanicoUuid(),
                utc(os.getExecucaoIniciadaEm()),
                utc(os.getExecucaoFinalizadaEm()),
                os.getObservacaoExecucao(),
                utc(os.getEntregueEm()),
                os.getRecebidoPor(),
                utc(os.getCreatedAt()),
                utc(atualizadoEm(os)),
                os.getValorTotalItens(),
                itens);
    }

    default OrdemDeServicoDetalheResponse toDetalheResponse(OrdemDeServicoDetalhe detalhe) {
        OrdemDeServico os = detalhe.os();
        List<ItemOsResponse> itens = os.getItens().stream().map(this::toItemResponse).toList();
        List<HistoricoStatusResponse> historico = detalhe.historico().stream().map(this::toHistoricoResponse).toList();
        return new OrdemDeServicoDetalheResponse(
                os.getId(),
                os.getClienteUuid(),
                os.getVeiculoUuid(),
                os.getDescricaoProblema(),
                os.getStatus().name(),
                os.getStatusEntrega().name(),
                os.getMotivoCancelamento(),
                os.getOrcamentoUuid(),
                utc(os.getDataAprovacao()),
                os.getMecanicoUuid(),
                utc(os.getExecucaoIniciadaEm()),
                utc(os.getExecucaoFinalizadaEm()),
                os.getObservacaoExecucao(),
                utc(os.getEntregueEm()),
                os.getRecebidoPor(),
                utc(os.getCreatedAt()),
                utc(atualizadoEm(os)),
                os.getValorTotalItens(),
                itens,
                historico);
    }

    default HistoricoStatusResponse toHistoricoResponse(StatusHistorico h) {
        return new HistoricoStatusResponse(
                h.statusAnterior() == null ? null : h.statusAnterior().name(),
                h.statusNovo().name(),
                h.usuarioId(),
                h.perfil(),
                utc(h.ocorridoEm()),
                h.observacao());
    }

    default ItemOsResponse toItemResponse(ItemOs item) {
        return new ItemOsResponse(
                item.getId(),
                item.getReferenciaUuid(),
                item.getTipo().name(),
                item.getDescricao(),
                item.getValorUnitario(),
                item.getQuantidade(),
                item.getValorTotal());
    }

    default OrdemDeServicoStatusResponse toStatusResponse(OrdemDeServico os) {
        return new OrdemDeServicoStatusResponse(
                os.getId(),
                os.getStatus().name(),
                os.getStatusEntrega().name(),
                utc(os.getCreatedAt()),
                utc(atualizadoEm(os)));
    }

    /** OS nunca alterada: a última alteração é a própria criação. */
    private static LocalDateTime atualizadoEm(OrdemDeServico os) {
        return os.getUpdatedAt() != null ? os.getUpdatedAt() : os.getCreatedAt();
    }

    /** Os instantes são gravados em UTC; a API os publica como {@code YYYY-MM-DDTHH:mm:ssZ}. */
    private static Instant utc(LocalDateTime instante) {
        return instante == null ? null : instante.toInstant(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);
    }
}

package com.fiap.mekano.os.domain.port.in;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.fiap.mekano.os.domain.model.OrdemDeServico;
import com.fiap.mekano.os.domain.model.StatusOS;

/**
 * Driving port (entrada) para os casos de uso de Ordem de Serviço.
 * Inclui as operações da API REST e os handlers disparados por eventos de Billing, Execution e
 * Supplies (Saga coreografada, RN-049). Todo handler é idempotente por estado e roda na transação do
 * consumidor, que grava {@code processed_events} só depois de aplicar a mudança (RN-008).
 */
public interface OrdemDeServicoServicePort {

    OrdemDeServico create(CreateOrdemDeServicoCommand command);

    OrdemDeServico update(UUID id, CreateOrdemDeServicoCommand command);

    OrdemDeServico findById(UUID id);

    /** Detalhamento: a OS com itens, orçamento, entrega e histórico de status. */
    OrdemDeServicoDetalhe detalhar(UUID id);

    List<OrdemDeServico> findAll(int page, int size, String sort);

    long countAll();

    List<OrdemDeServico> findAllWithFilters(StatusOS status, UUID clienteUuid, UUID veiculoUuid,
                                            LocalDateTime dataInicio, LocalDateTime dataFim,
                                            int page, int size);

    long countAllWithFilters(StatusOS status, UUID clienteUuid, UUID veiculoUuid,
                             LocalDateTime dataInicio, LocalDateTime dataFim);

    OrdemDeServico iniciarDiagnostico(UUID id);

    OrdemDeServico finalizarDiagnostico(FinalizarDiagnosticoCommand command);

    OrdemDeServico iniciarExecucao(IniciarExecucaoCommand command);

    OrdemDeServico cancelar(CancelarOSCommand command);

    OrdemDeServico entregar(EntregarOSCommand command);

    // ───────────── Handlers de eventos (os-inbound.fifo) ─────────────

    /** {@code OrcamentoGerado}: liga o orçamento à OS (inicial ou refeito) ou guarda o adendo (RN-012, RN-020). */
    void registrarOrcamentoGerado(OrcamentoGeradoCommand command);

    /** {@code OrcamentoAprovado}: inicial leva a OS a {@code AGUARDANDO_EXECUCAO}; adendo atualiza o escopo. */
    void registrarOrcamentoAprovado(DecisaoOrcamentoCommand command);

    /** {@code OrcamentoReprovado}: inicial cancela a OS; adendo descarta o item adicional (RN-019, RN-020). */
    void registrarOrcamentoReprovado(DecisaoOrcamentoCommand command);

    /** {@code OrcamentoExpirado}: inicial cancela a OS; adendo descarta o item adicional (RN-017). */
    void registrarOrcamentoExpirado(DecisaoOrcamentoCommand command);

    /** {@code PagamentoConfirmado}: aplica {@code entregaLiberada} sem avançar o status (RN-022, RN-059). */
    void aplicarPagamentoConfirmado(PagamentoConfirmadoCommand command);

    /** {@code PagamentoEstornado}: volta a bloquear a entrega se ainda não entregue (RN-026). */
    void aplicarPagamentoEstornado(EventoOsCommand command);

    /** {@code CobrancaFalhou}: volta a OS {@code FINALIZADA} ao status anterior (RN-014). */
    void compensarCobrancaFalhou(EventoOsCommand command);

    /** {@code ExecucaoFinalizada}: finaliza a OS e publica {@code OSFinalizada} (RN-007, RN-008). */
    void finalizarPorExecucao(ExecucaoFinalizadaCommand command);

    /** {@code ReservaPecasRecusada}: compensação da recusa de reserva do Supplies (RN-043). */
    void compensarReservaRecusada(ReservaPecasRecusadaCommand command);

    // ───────────── Consultas ─────────────

    Optional<Double> calcularTempoMedioExecucao(LocalDateTime dataInicio, LocalDateTime dataFim);

    Map<UUID, Double> calcularTempoMedioPorMecanico(LocalDateTime dataInicio, LocalDateTime dataFim);

    boolean clientePossuiOsAtiva(UUID clienteUuid);

    /**
     * Quantidade de OS não encerradas (fora de {@code ENTREGUE} e {@code CANCELADA}) do cliente e/ou
     * com a peça informada (RN-031, consulta do Registry).
     */
    long contarNaoEncerradas(UUID clienteUuid, UUID pecaUuid);
}

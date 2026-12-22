package com.fiap.mekano.os.application.service.ordemdeservico;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.jboss.logging.Logger;

import com.fiap.mekano.os.domain.event.DiagnosticoFinalizadoEvent;
import com.fiap.mekano.os.domain.event.OSCanceladaEvent;
import com.fiap.mekano.os.domain.event.OSEntregueEvent;
import com.fiap.mekano.os.domain.event.OSExecucaoIniciadaEvent;
import com.fiap.mekano.os.domain.event.OSFinalizadaEvent;
import com.fiap.mekano.os.domain.event.OrdemDeServicoCriadaEvent;
import com.fiap.mekano.os.domain.event.OsDomainEvent;
import com.fiap.mekano.os.domain.event.OsTransitionedEvent;
import com.fiap.mekano.os.domain.event.RefazerOrcamentoSolicitadoEvent;
import com.fiap.mekano.os.domain.event.ReservaPecasSolicitadaEvent;
import com.fiap.mekano.os.domain.exception.AppException;
import com.fiap.mekano.os.domain.exception.Messages;
import com.fiap.mekano.os.domain.model.Ator;
import com.fiap.mekano.os.domain.model.ItemOs;
import com.fiap.mekano.os.domain.model.OrdemDeServico;
import com.fiap.mekano.os.domain.model.StatusHistorico;
import com.fiap.mekano.os.domain.model.StatusOS;
import com.fiap.mekano.os.domain.model.TipoOrcamento;
import com.fiap.mekano.os.domain.port.in.CancelarOSCommand;
import com.fiap.mekano.os.domain.port.in.CreateItemOsCommand;
import com.fiap.mekano.os.domain.port.in.CreateOrdemDeServicoCommand;
import com.fiap.mekano.os.domain.port.in.DecisaoOrcamentoCommand;
import com.fiap.mekano.os.domain.port.in.EntregarOSCommand;
import com.fiap.mekano.os.domain.port.in.EventoOsCommand;
import com.fiap.mekano.os.domain.port.in.ExecucaoFinalizadaCommand;
import com.fiap.mekano.os.domain.port.in.FinalizarDiagnosticoCommand;
import com.fiap.mekano.os.domain.port.in.IniciarExecucaoCommand;
import com.fiap.mekano.os.domain.port.in.OrcamentoGeradoCommand;
import com.fiap.mekano.os.domain.port.in.OrdemDeServicoDetalhe;
import com.fiap.mekano.os.domain.port.in.OrdemDeServicoServicePort;
import com.fiap.mekano.os.domain.port.in.PagamentoConfirmadoCommand;
import com.fiap.mekano.os.domain.port.in.ReservaPecasRecusadaCommand;
import com.fiap.mekano.os.domain.port.out.AtorPort;
import com.fiap.mekano.os.domain.port.out.CatalogoQueryPort;
import com.fiap.mekano.os.domain.port.out.ClienteQueryPort;
import com.fiap.mekano.os.domain.port.out.EventPublisher;
import com.fiap.mekano.os.domain.port.out.OrdemDeServicoRepositoryPort;
import com.fiap.mekano.os.domain.port.out.StatusHistoricoPort;
import com.fiap.mekano.os.domain.port.out.VeiculoQueryPort;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

/**
 * Caso de uso de {@link OrdemDeServico}.
 *
 * <p>Orquestra validações cross-contexto via query ports, transições no domínio, histórico de status
 * (RN-006) e publicação de eventos via {@link EventPublisher} (Outbox na mesma transação). A OS não
 * chama Supplies nem Billing: efeitos entre serviços são só eventos (Saga coreografada, RN-049).
 * Handlers de evento são idempotentes por estado e atuam como {@link Ator#SISTEMA}.
 */
@ApplicationScoped
public class OrdemDeServicoService implements OrdemDeServicoServicePort {

    private static final Logger LOG = Logger.getLogger(OrdemDeServicoService.class);

    private static final List<StatusOS> STATUS_ATIVOS = List.of(
            StatusOS.RECEBIDA,
            StatusOS.EM_DIAGNOSTICO,
            StatusOS.AGUARDANDO_APROVACAO,
            StatusOS.AGUARDANDO_EXECUCAO,
            StatusOS.EM_EXECUCAO);

    static final String MOTIVO_REPROVADO = "Orçamento reprovado pelo cliente";
    static final String MOTIVO_EXPIRADO = "Orçamento expirado sem aprovação em 72 horas";

    private final OrdemDeServicoRepositoryPort repository;
    private final StatusHistoricoPort historico;
    private final EventPublisher eventPublisher;
    private final AtorPort atorPort;
    private final ClienteQueryPort clienteQuery;
    private final VeiculoQueryPort veiculoQuery;
    private final CatalogoQueryPort catalogoQuery;

    @SuppressWarnings("java:S107")
    public OrdemDeServicoService(OrdemDeServicoRepositoryPort repository,
                                 StatusHistoricoPort historico,
                                 EventPublisher eventPublisher,
                                 AtorPort atorPort,
                                 ClienteQueryPort clienteQuery,
                                 VeiculoQueryPort veiculoQuery,
                                 CatalogoQueryPort catalogoQuery) {
        this.repository = repository;
        this.historico = historico;
        this.eventPublisher = eventPublisher;
        this.atorPort = atorPort;
        this.clienteQuery = clienteQuery;
        this.veiculoQuery = veiculoQuery;
        this.catalogoQuery = catalogoQuery;
    }

    // ───────────── Comandos da API ─────────────

    @Override
    @Transactional
    public OrdemDeServico create(CreateOrdemDeServicoCommand command) {
        validarClienteEVeiculo(command.clienteUuid(), command.veiculoUuid());

        OrdemDeServico os = OrdemDeServico.create(
                command.clienteUuid(), command.veiculoUuid(), command.descricaoProblema());
        resolverItens(command.itens()).forEach(os::adicionarItem);

        OrdemDeServico saved = repository.save(os);
        eventPublisher.publish(OrdemDeServicoCriadaEvent.of(
                saved.getId(), saved.getClienteUuid(), saved.getVeiculoUuid(), saved.getDescricaoProblema()));
        registrarTransicao(saved, null, "OS criada", atorPort.atual(), null);
        return saved;
    }

    @Override
    @Transactional
    public OrdemDeServico update(UUID id, CreateOrdemDeServicoCommand command) {
        OrdemDeServico os = findById(id);
        validarClienteEVeiculo(command.clienteUuid(), command.veiculoUuid());

        os.atualizar(command.clienteUuid(), command.veiculoUuid(), command.descricaoProblema());
        os.substituirItens(resolverItens(command.itens()));
        return repository.save(os);
    }

    @Override
    public OrdemDeServico findById(UUID id) {
        return repository.findById(id)
                .orElseThrow(() -> AppException.notFound(Messages.get("os.not.found", id)));
    }

    @Override
    public OrdemDeServicoDetalhe detalhar(UUID id) {
        OrdemDeServico os = findById(id);
        return new OrdemDeServicoDetalhe(os, historico.listarPorOs(os.getId()));
    }

    @Override
    public List<OrdemDeServico> findAll(int page, int size, String sort) {
        return repository.findAll(page, size, sort);
    }

    @Override
    public long countAll() {
        return repository.countAll();
    }

    @Override
    public List<OrdemDeServico> findAllWithFilters(StatusOS status, UUID clienteUuid, UUID veiculoUuid,
                                                   LocalDateTime dataInicio, LocalDateTime dataFim,
                                                   int page, int size) {
        return repository.findAllWithFilters(status, clienteUuid, veiculoUuid, dataInicio, dataFim, page, size);
    }

    @Override
    public long countAllWithFilters(StatusOS status, UUID clienteUuid, UUID veiculoUuid,
                                    LocalDateTime dataInicio, LocalDateTime dataFim) {
        return repository.countAllWithFilters(status, clienteUuid, veiculoUuid, dataInicio, dataFim);
    }

    @Override
    @Transactional
    public OrdemDeServico iniciarDiagnostico(UUID id) {
        OrdemDeServico os = findById(id);
        StatusOS anterior = os.getStatus();
        os.iniciarDiagnostico();
        OrdemDeServico saved = repository.save(os);
        registrarTransicao(saved, anterior, "Diagnóstico iniciado", atorPort.atual(), null);
        return saved;
    }

    @Override
    @Transactional
    public OrdemDeServico finalizarDiagnostico(FinalizarDiagnosticoCommand command) {
        OrdemDeServico os = findById(command.osUuid());
        StatusOS anterior = os.getStatus();

        resolverItens(command.itens()).forEach(os::adicionarItem);
        os.finalizarDiagnostico();

        OrdemDeServico saved = repository.save(os);
        eventPublisher.publish(DiagnosticoFinalizadoEvent.of(
                saved.getId(), saved.getClienteUuid(), command.descricao(),
                saved.getItens(), saved.getValorTotalItens()));
        registrarTransicao(saved, anterior, command.descricao(), atorPort.atual(), null);
        return saved;
    }

    @Override
    @Transactional
    public OrdemDeServico iniciarExecucao(IniciarExecucaoCommand command) {
        OrdemDeServico os = findById(command.osUuid());
        StatusOS anterior = os.getStatus();
        os.iniciarExecucao(command.mecanicoUuid(), command.observacao());

        OrdemDeServico saved = repository.save(os);
        eventPublisher.publish(OSExecucaoIniciadaEvent.of(
                saved.getId(), command.mecanicoUuid(), command.observacao()));
        registrarTransicao(saved, anterior, command.observacao(), atorPort.atual(), null);
        return saved;
    }

    @Override
    @Transactional
    public OrdemDeServico cancelar(CancelarOSCommand command) {
        return cancelarInterno(findById(command.osUuid()), command.motivo(), atorPort.atual(), null);
    }

    @Override
    @Transactional
    public OrdemDeServico entregar(EntregarOSCommand command) {
        OrdemDeServico os = findById(command.osUuid());
        StatusOS anterior = os.getStatus();
        os.entregar(command.recebidoPor());

        OrdemDeServico saved = repository.save(os);
        eventPublisher.publish(OSEntregueEvent.of(saved.getId(), command.recebidoPor()));
        registrarTransicao(saved, anterior, "Entregue a " + saved.getRecebidoPor(), atorPort.atual(), null);
        return saved;
    }

    // ───────────── Handlers de eventos ─────────────

    @Override
    @Transactional
    public void registrarOrcamentoGerado(OrcamentoGeradoCommand command) {
        OrdemDeServico os = findById(command.osUuid());
        if (command.tipo() == TipoOrcamento.ADENDO) {
            if (os.getStatus() != StatusOS.EM_EXECUCAO) {
                LOG.warnf("OrcamentoGerado (adendo) ignorado: OS %s está %s", os.getId(), os.getStatus());
                return;
            }
            List<ItemOs> itens = command.itens().stream()
                    .map(i -> ItemOs.paraAdendo(command.orcamentoUuid(), i.referenciaUuid(), i.tipo(),
                            i.descricao(), i.valorUnitario(), i.quantidade()))
                    .toList();
            os.receberAdendo(command.orcamentoUuid(), itens);
        } else {
            if (os.getStatus() != StatusOS.AGUARDANDO_APROVACAO) {
                LOG.warnf("OrcamentoGerado ignorado: OS %s está %s", os.getId(), os.getStatus());
                return;
            }
            os.registrarOrcamentoGerado(command.orcamentoUuid());
        }
        repository.save(os);
    }

    @Override
    @Transactional
    public void registrarOrcamentoAprovado(DecisaoOrcamentoCommand command) {
        OrdemDeServico os = findById(command.osUuid());
        if (command.tipo() == TipoOrcamento.ADENDO) {
            aprovarAdendo(os, command);
            return;
        }
        if (os.getStatus() == StatusOS.AGUARDANDO_EXECUCAO
                && command.orcamentoUuid() != null && command.orcamentoUuid().equals(os.getOrcamentoUuid())) {
            return; // já aplicado (idempotência por estado)
        }
        if (os.getStatus() != StatusOS.AGUARDANDO_APROVACAO || orcamentoDiverge(os, command.orcamentoUuid())) {
            LOG.warnf("OrcamentoAprovado %s ignorado: OS %s está %s (orçamento vigente %s)",
                    command.orcamentoUuid(), os.getId(), os.getStatus(), os.getOrcamentoUuid());
            return;
        }
        StatusOS anterior = os.getStatus();
        os.registrarAprovacaoOrcamento(command.orcamentoUuid());
        OrdemDeServico saved = repository.save(os);
        registrarTransicao(saved, anterior, "Orçamento aprovado: " + command.orcamentoUuid(),
                Ator.SISTEMA, command.eventId());
        publicarReserva(saved, command.orcamentoUuid(), TipoOrcamento.INICIAL, saved.pecasDoOrcamentoInicial());
    }

    @Override
    @Transactional
    public void registrarOrcamentoReprovado(DecisaoOrcamentoCommand command) {
        encerrarOrcamento(command, MOTIVO_REPROVADO);
    }

    @Override
    @Transactional
    public void registrarOrcamentoExpirado(DecisaoOrcamentoCommand command) {
        encerrarOrcamento(command, MOTIVO_EXPIRADO);
    }

    @Override
    @Transactional
    public void aplicarPagamentoConfirmado(PagamentoConfirmadoCommand command) {
        OrdemDeServico os = findById(command.osUuid());
        os.aplicarPagamentoConfirmado(command.entregaLiberada());
        repository.save(os);
    }

    @Override
    @Transactional
    public void aplicarPagamentoEstornado(EventoOsCommand command) {
        OrdemDeServico os = findById(command.osUuid());
        os.aplicarPagamentoEstornado();
        repository.save(os);
    }

    @Override
    @Transactional
    public void compensarCobrancaFalhou(EventoOsCommand command) {
        OrdemDeServico os = findById(command.osUuid());
        if (os.getStatus() != StatusOS.FINALIZADA) {
            // Já compensada (falha repetida), entregue (nunca reverte) ou fora do fluxo: sem efeito.
            LOG.infof("CobrancaFalhou sem efeito: OS %s está %s", os.getId(), os.getStatus());
            return;
        }
        StatusOS anterior = historico.ultimoStatusAnterior(os.getId(), StatusOS.FINALIZADA)
                .orElse(StatusOS.EM_EXECUCAO);
        os.reverterFinalizacao(anterior);
        OrdemDeServico saved = repository.save(os);
        registrarTransicao(saved, StatusOS.FINALIZADA, "Falha na cobrança: finalização revertida",
                Ator.SISTEMA, command.eventId());
    }

    @Override
    @Transactional
    public void finalizarPorExecucao(ExecucaoFinalizadaCommand command) {
        OrdemDeServico os = findById(command.osUuid());
        if (os.getStatus() == StatusOS.FINALIZADA || os.getStatus() == StatusOS.ENTREGUE) {
            return; // reenvio de finalização já aplicada: sem efeito (RN-008)
        }
        if (os.getStatus() != StatusOS.EM_EXECUCAO) {
            LOG.warnf("ExecucaoFinalizada ignorado: OS %s está %s", os.getId(), os.getStatus());
            return;
        }
        StatusOS anterior = os.getStatus();
        // O instante vem do relogio da OS (mesmo de execucaoIniciadaEm): o finalizadaEm do Execution nao traz fuso.
        os.finalizarExecucao(null, command.observacao());
        OrdemDeServico saved = repository.save(os);
        eventPublisher.publish(OSFinalizadaEvent.of(
                saved.getId(), saved.getClienteUuid(), saved.getOrcamentoUuid(), saved.getValorTotalItens()));
        registrarTransicao(saved, anterior, command.observacao(), Ator.SISTEMA, command.eventId());
    }

    @Override
    @Transactional
    public void compensarReservaRecusada(ReservaPecasRecusadaCommand command) {
        OrdemDeServico os = findById(command.osUuid());
        List<RefazerOrcamentoSolicitadoEvent.ItemRecusado> recusados = command.itens().stream()
                .map(i -> new RefazerOrcamentoSolicitadoEvent.ItemRecusado(i.pecaUuid(), i.motivo()))
                .toList();

        if (command.tipo() == TipoOrcamento.ADENDO) {
            if (os.getStatus() != StatusOS.EM_EXECUCAO || !os.devolverAdendoAPendente(command.orcamentoUuid())) {
                LOG.warnf("ReservaPecasRecusada (adendo) sem efeito: OS %s está %s", os.getId(), os.getStatus());
                return;
            }
            repository.save(os);
            eventPublisher.publish(RefazerOrcamentoSolicitadoEvent.of(
                    os.getId(), command.orcamentoUuid(), TipoOrcamento.ADENDO, recusados));
            return;
        }
        if (os.getStatus() == StatusOS.AGUARDANDO_APROVACAO) {
            return; // compensação já aplicada
        }
        if (os.getStatus() != StatusOS.AGUARDANDO_EXECUCAO) {
            LOG.warnf("ReservaPecasRecusada ignorado: OS %s está %s", os.getId(), os.getStatus());
            return;
        }
        StatusOS anterior = os.getStatus();
        os.voltarParaAguardandoAprovacao();
        OrdemDeServico saved = repository.save(os);
        registrarTransicao(saved, anterior, "Reserva de peças recusada: novo orçamento solicitado",
                Ator.SISTEMA, command.eventId());
        eventPublisher.publish(RefazerOrcamentoSolicitadoEvent.of(
                saved.getId(), command.orcamentoUuid(), TipoOrcamento.INICIAL, recusados));
    }

    // ───────────── Consultas ─────────────

    @Override
    public Optional<Double> calcularTempoMedioExecucao(LocalDateTime dataInicio, LocalDateTime dataFim) {
        return repository.calcularTempoMedioExecucao(dataInicio, dataFim);
    }

    @Override
    public Map<UUID, Double> calcularTempoMedioPorMecanico(LocalDateTime dataInicio, LocalDateTime dataFim) {
        return repository.calcularTempoMedioPorMecanico(dataInicio, dataFim);
    }

    @Override
    public boolean clientePossuiOsAtiva(UUID clienteUuid) {
        return repository.existsByClienteUuidAndStatusIn(clienteUuid, STATUS_ATIVOS);
    }

    @Override
    public long contarNaoEncerradas(UUID clienteUuid, UUID pecaUuid) {
        if (clienteUuid == null && pecaUuid == null) {
            throw AppException.badRequest(Messages.get("os.consulta.filtro.required"));
        }
        return repository.contarNaoEncerradas(clienteUuid, pecaUuid);
    }

    // ───────────── Helpers ─────────────

    private void aprovarAdendo(OrdemDeServico os, DecisaoOrcamentoCommand command) {
        if (os.getStatus() != StatusOS.EM_EXECUCAO) {
            LOG.warnf("OrcamentoAprovado (adendo) ignorado: OS %s está %s", os.getId(), os.getStatus());
            return;
        }
        List<ItemOs> aprovados = os.aprovarAdendo(command.orcamentoUuid());
        if (aprovados.isEmpty()) {
            LOG.infof("OrcamentoAprovado (adendo %s) sem itens a aplicar na OS %s", command.orcamentoUuid(), os.getId());
            return;
        }
        repository.save(os);
        publicarReserva(os, command.orcamentoUuid(), TipoOrcamento.ADENDO,
                aprovados.stream().filter(ItemOs::isPeca).toList());
    }

    /** Reprovação ou expiração: inicial cancela a OS; adendo descarta o item adicional sem cancelar. */
    private void encerrarOrcamento(DecisaoOrcamentoCommand command, String motivoPadrao) {
        OrdemDeServico os = findById(command.osUuid());
        if (command.tipo() == TipoOrcamento.ADENDO) {
            if (os.descartarAdendo(command.orcamentoUuid())) {
                repository.save(os);
            }
            return;
        }
        if (os.getStatus() == StatusOS.CANCELADA) {
            return; // idempotência por estado
        }
        if (os.getStatus() != StatusOS.AGUARDANDO_APROVACAO || orcamentoDiverge(os, command.orcamentoUuid())) {
            LOG.warnf("Decisão de orçamento %s ignorada: OS %s está %s (orçamento vigente %s)",
                    command.orcamentoUuid(), os.getId(), os.getStatus(), os.getOrcamentoUuid());
            return;
        }
        String motivo = command.motivo() != null && !command.motivo().isBlank() ? command.motivo() : motivoPadrao;
        cancelarInterno(os, motivo, Ator.SISTEMA, command.eventId());
    }

    private static boolean orcamentoDiverge(OrdemDeServico os, UUID orcamentoUuid) {
        return os.getOrcamentoUuid() != null && orcamentoUuid != null && !os.getOrcamentoUuid().equals(orcamentoUuid);
    }

    private OrdemDeServico cancelarInterno(OrdemDeServico os, String motivo, Ator ator, UUID eventId) {
        StatusOS anterior = os.getStatus();
        os.cancelar(motivo);
        OrdemDeServico saved = repository.save(os);
        eventPublisher.publish(OSCanceladaEvent.of(
                saved.getId(), saved.getOrcamentoUuid(), saved.getMotivoCancelamento()));
        registrarTransicao(saved, anterior, saved.getMotivoCancelamento(), ator, eventId);
        return saved;
    }

    /** Grava o histórico (mesma transação) e publica {@code OsTransitioned} (RN-006). */
    private void registrarTransicao(OrdemDeServico os, StatusOS anterior, String observacao, Ator ator, UUID eventId) {
        historico.registrar(new StatusHistorico(
                os.getId(), anterior, os.getStatus(), ator.usuarioId(), ator.perfil(),
                OsDomainEvent.agoraUtc(), eventId, observacao));
        eventPublisher.publish(OsTransitionedEvent.of(os.getId(), anterior, os.getStatus(), observacao, ator));
    }

    /** Publica o pedido de reserva (só peças); sem peças não há o que reservar. */
    private void publicarReserva(OrdemDeServico os, UUID orcamentoUuid, TipoOrcamento tipo, List<ItemOs> pecas) {
        Map<UUID, Long> porPeca = new LinkedHashMap<>();
        pecas.forEach(p -> porPeca.merge(p.getReferenciaUuid(), p.getQuantidade(), Long::sum));
        if (porPeca.isEmpty()) {
            return;
        }
        List<ReservaPecasSolicitadaEvent.PecaReserva> itens = porPeca.entrySet().stream()
                .map(e -> new ReservaPecasSolicitadaEvent.PecaReserva(e.getKey(), e.getValue()))
                .toList();
        eventPublisher.publish(ReservaPecasSolicitadaEvent.of(os.getId(), orcamentoUuid, tipo, itens));
    }

    private void validarClienteEVeiculo(UUID clienteUuid, UUID veiculoUuid) {
        if (!clienteQuery.existsActiveById(clienteUuid)) {
            throw AppException.notFound(Messages.get("cliente.not.found", clienteUuid));
        }
        var veiculo = veiculoQuery.buscarAtivo(veiculoUuid)
                .orElseThrow(() -> AppException.notFound(Messages.get("veiculo.not.found", veiculoUuid)));
        if (!clienteUuid.equals(veiculo.clienteUuid())) {
            throw AppException.unprocessable(Messages.get("os.veiculo.outro.cliente"));
        }
    }

    private List<ItemOs> resolverItens(List<CreateItemOsCommand> comandos) {
        if (comandos == null || comandos.isEmpty()) {
            return List.of();
        }
        return comandos.stream().map(cmd -> {
            var snapshot = catalogoQuery.buscarItem(cmd.referenciaUuid(), cmd.tipo())
                    .filter(CatalogoQueryPort.CatalogoItemSnapshot::ativo)
                    .orElseThrow(() -> AppException.notFound(
                            Messages.get("catalogo.item.not.found", cmd.tipo(), cmd.referenciaUuid())));
            BigDecimal valor = snapshot.valorUnitario();
            return ItemOs.create(
                    snapshot.referenciaUuid(),
                    snapshot.tipo(),
                    snapshot.descricao(),
                    valor,
                    cmd.quantidade());
        }).toList();
    }
}

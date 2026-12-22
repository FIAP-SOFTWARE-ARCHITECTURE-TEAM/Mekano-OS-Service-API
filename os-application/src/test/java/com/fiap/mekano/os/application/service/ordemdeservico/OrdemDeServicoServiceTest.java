package com.fiap.mekano.os.application.service.ordemdeservico;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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
import com.fiap.mekano.os.domain.model.Ator;
import com.fiap.mekano.os.domain.model.ItemOs;
import com.fiap.mekano.os.domain.model.OrdemDeServico;
import com.fiap.mekano.os.domain.model.StatusEntrega;
import com.fiap.mekano.os.domain.model.StatusHistorico;
import com.fiap.mekano.os.domain.model.StatusOS;
import com.fiap.mekano.os.domain.model.TipoItemOs;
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
import com.fiap.mekano.os.domain.port.in.PagamentoConfirmadoCommand;
import com.fiap.mekano.os.domain.port.in.ReservaPecasRecusadaCommand;
import com.fiap.mekano.os.domain.port.out.AtorPort;
import com.fiap.mekano.os.domain.port.out.CatalogoQueryPort;
import com.fiap.mekano.os.domain.port.out.CatalogoQueryPort.CatalogoItemSnapshot;
import com.fiap.mekano.os.domain.port.out.ClienteQueryPort;
import com.fiap.mekano.os.domain.port.out.EventPublisher;
import com.fiap.mekano.os.domain.port.out.OrdemDeServicoRepositoryPort;
import com.fiap.mekano.os.domain.port.out.StatusHistoricoPort;
import com.fiap.mekano.os.domain.port.out.VeiculoQueryPort;
import com.fiap.mekano.os.domain.port.out.VeiculoQueryPort.VeiculoSnapshot;

@ExtendWith(MockitoExtension.class)
class OrdemDeServicoServiceTest {

    private static final UUID CLIENTE = UUID.randomUUID();
    private static final UUID VEICULO = UUID.randomUUID();
    private static final UUID PECA = UUID.randomUUID();
    private static final UUID SERVICO = UUID.randomUUID();
    private static final UUID MECANICO = UUID.randomUUID();
    private static final UUID ORCAMENTO = UUID.randomUUID();
    private static final UUID ADENDO = UUID.randomUUID();
    private static final Ator RECEPCAO = new Ator("recep-1", "RECEPCIONISTA");

    @Mock
    OrdemDeServicoRepositoryPort repository;
    @Mock
    StatusHistoricoPort historico;
    @Mock
    EventPublisher eventPublisher;
    @Mock
    AtorPort atorPort;
    @Mock
    ClienteQueryPort clienteQuery;
    @Mock
    VeiculoQueryPort veiculoQuery;
    @Mock
    CatalogoQueryPort catalogoQuery;

    @InjectMocks
    OrdemDeServicoService service;

    @BeforeEach
    void setup() {
        lenient().when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(atorPort.atual()).thenReturn(RECEPCAO);
    }

    // ───────────── helpers ─────────────

    private static ItemOs peca(long qtd) {
        return ItemOs.create(PECA, TipoItemOs.PECA, "Pastilha", new BigDecimal("100.00"), qtd);
    }

    private static ItemOs servico() {
        return ItemOs.create(SERVICO, TipoItemOs.SERVICO, "Alinhamento", new BigDecimal("80.00"), 1L);
    }

    private OrdemDeServico osEm(StatusOS alvo) {
        OrdemDeServico os = OrdemDeServico.create(CLIENTE, VEICULO, "Barulho no freio");
        os.adicionarItem(peca(2));
        os.adicionarItem(servico());
        os.iniciarDiagnostico();
        if (alvo == StatusOS.EM_DIAGNOSTICO) {
            return os;
        }
        os.finalizarDiagnostico();
        os.registrarOrcamentoGerado(ORCAMENTO);
        if (alvo == StatusOS.AGUARDANDO_APROVACAO) {
            return os;
        }
        os.registrarAprovacaoOrcamento(ORCAMENTO);
        if (alvo == StatusOS.AGUARDANDO_EXECUCAO) {
            return os;
        }
        os.iniciarExecucao(MECANICO, "ok");
        if (alvo == StatusOS.EM_EXECUCAO) {
            return os;
        }
        os.finalizarExecucao(null, "pronto");
        return os;
    }

    private OrdemDeServico existente(StatusOS alvo) {
        OrdemDeServico os = osEm(alvo);
        when(repository.findById(os.getId())).thenReturn(Optional.of(os));
        return os;
    }

    private List<OsDomainEvent> eventosPublicados() {
        ArgumentCaptor<OsDomainEvent> captor = ArgumentCaptor.forClass(OsDomainEvent.class);
        verify(eventPublisher, atLeastOnce()).publish(captor.capture());
        return captor.getAllValues();
    }

    @SuppressWarnings("unchecked")
    private <T extends OsDomainEvent> T evento(Class<T> tipo) {
        return (T) eventosPublicados().stream().filter(tipo::isInstance).findFirst()
                .orElseThrow(() -> new AssertionError("evento não publicado: " + tipo.getSimpleName()));
    }

    private boolean publicou(Class<? extends OsDomainEvent> tipo) {
        return eventosPublicados().stream().anyMatch(tipo::isInstance);
    }

    private StatusHistorico historicoGravado() {
        ArgumentCaptor<StatusHistorico> captor = ArgumentCaptor.forClass(StatusHistorico.class);
        verify(historico).registrar(captor.capture());
        return captor.getValue();
    }

    private void prepararCriacao() {
        when(clienteQuery.existsActiveById(CLIENTE)).thenReturn(true);
        when(veiculoQuery.buscarAtivo(VEICULO)).thenReturn(Optional.of(new VeiculoSnapshot(VEICULO, CLIENTE, true)));
    }

    // ───────────── criação e validações ─────────────

    @Test
    void createGravaHistoricoDaCriacaoEPublicaEventosComOAutor() {
        prepararCriacao();
        when(catalogoQuery.buscarItem(PECA, TipoItemOs.PECA)).thenReturn(Optional.of(
                new CatalogoItemSnapshot(PECA, TipoItemOs.PECA, "Pastilha", new BigDecimal("120.00"), true)));

        OrdemDeServico os = service.create(new CreateOrdemDeServicoCommand(CLIENTE, VEICULO, "Freio",
                List.of(new CreateItemOsCommand(PECA, TipoItemOs.PECA, 2L))));

        assertThat(os.getStatus()).isEqualTo(StatusOS.RECEBIDA);
        assertThat(os.getValorTotalItens()).isEqualByComparingTo("240.00");
        StatusHistorico h = historicoGravado();
        assertThat(h.statusAnterior()).isNull();
        assertThat(h.statusNovo()).isEqualTo(StatusOS.RECEBIDA);
        assertThat(h.usuarioId()).isEqualTo("recep-1");
        assertThat(h.perfil()).isEqualTo("RECEPCIONISTA");
        assertThat(evento(OrdemDeServicoCriadaEvent.class).clienteUuid()).isEqualTo(CLIENTE);
        OsTransitionedEvent transicao = evento(OsTransitionedEvent.class);
        assertThat(transicao.statusAnterior()).isNull();
        assertThat(transicao.usuarioId()).isEqualTo("recep-1");
        assertThat(transicao.perfil()).isEqualTo("RECEPCIONISTA");
    }

    @Test
    void createRecusaClienteInexistenteOuInativoCom404() {
        when(clienteQuery.existsActiveById(CLIENTE)).thenReturn(false);

        assertThatThrownBy(() -> service.create(new CreateOrdemDeServicoCommand(CLIENTE, VEICULO, "x", List.of())))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(404);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void createRecusaVeiculoInexistenteOuInativoCom404() {
        when(clienteQuery.existsActiveById(CLIENTE)).thenReturn(true);
        when(veiculoQuery.buscarAtivo(VEICULO)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(new CreateOrdemDeServicoCommand(CLIENTE, VEICULO, "x", List.of())))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(404);
    }

    @Test
    void createRecusaVeiculoDeOutroClienteCom422SemCriarOsNemEvento() {
        when(clienteQuery.existsActiveById(CLIENTE)).thenReturn(true);
        when(veiculoQuery.buscarAtivo(VEICULO))
                .thenReturn(Optional.of(new VeiculoSnapshot(VEICULO, UUID.randomUUID(), true)));

        assertThatThrownBy(() -> service.create(new CreateOrdemDeServicoCommand(CLIENTE, VEICULO, "x", List.of())))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(422);
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void createRecusaItemInexistenteOuInativoCom404EValorZeroCom400() {
        prepararCriacao();
        var cmd = new CreateOrdemDeServicoCommand(CLIENTE, VEICULO, "x",
                List.of(new CreateItemOsCommand(PECA, TipoItemOs.PECA, 1L)));

        when(catalogoQuery.buscarItem(PECA, TipoItemOs.PECA)).thenReturn(Optional.of(
                new CatalogoItemSnapshot(PECA, TipoItemOs.PECA, "Pastilha", BigDecimal.TEN, false)));
        assertThatThrownBy(() -> service.create(cmd))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(404);

        when(catalogoQuery.buscarItem(PECA, TipoItemOs.PECA)).thenReturn(Optional.of(
                new CatalogoItemSnapshot(PECA, TipoItemOs.PECA, "Pastilha", BigDecimal.ZERO, true)));
        assertThatThrownBy(() -> service.create(cmd))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(400);
    }

    @Test
    void updateSoEmRecebidaSenao409() {
        prepararCriacao();
        OrdemDeServico recebida = OrdemDeServico.create(CLIENTE, VEICULO, "x");
        when(repository.findById(recebida.getId())).thenReturn(Optional.of(recebida));
        assertThat(service.update(recebida.getId(), new CreateOrdemDeServicoCommand(
                CLIENTE, VEICULO, "nova", List.of())).getDescricaoProblema()).isEqualTo("nova");

        OrdemDeServico emDiagnostico = osEm(StatusOS.EM_DIAGNOSTICO);
        when(repository.findById(emDiagnostico.getId())).thenReturn(Optional.of(emDiagnostico));
        assertThatThrownBy(() -> service.update(emDiagnostico.getId(), new CreateOrdemDeServicoCommand(
                CLIENTE, VEICULO, "nova", List.of())))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(409);
    }

    @Test
    void findByIdInexistenteLancaNotFound() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findById(id))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(404);
    }

    // ───────────── transições da API ─────────────

    @Test
    void iniciarDiagnosticoGravaHistoricoEPublicaTransicao() {
        OrdemDeServico os = OrdemDeServico.create(CLIENTE, VEICULO, "x");
        when(repository.findById(os.getId())).thenReturn(Optional.of(os));

        service.iniciarDiagnostico(os.getId());

        StatusHistorico h = historicoGravado();
        assertThat(h.statusAnterior()).isEqualTo(StatusOS.RECEBIDA);
        assertThat(h.statusNovo()).isEqualTo(StatusOS.EM_DIAGNOSTICO);
        assertThat(evento(OsTransitionedEvent.class).statusNovo()).isEqualTo(StatusOS.EM_DIAGNOSTICO);
    }

    @Test
    void finalizarDiagnosticoPublicaDiagnosticoFinalizadoComClienteItensETotal() {
        OrdemDeServico os = osEm(StatusOS.EM_DIAGNOSTICO);
        when(repository.findById(os.getId())).thenReturn(Optional.of(os));

        service.finalizarDiagnostico(new FinalizarDiagnosticoCommand(os.getId(), "Trocar pastilhas", List.of()));

        DiagnosticoFinalizadoEvent ev = evento(DiagnosticoFinalizadoEvent.class);
        assertThat(ev.clienteUuid()).isEqualTo(CLIENTE);
        assertThat(ev.itens()).hasSize(2);
        assertThat(ev.valorTotal()).isEqualByComparingTo("280.00");
        assertThat(historicoGravado().statusNovo()).isEqualTo(StatusOS.AGUARDANDO_APROVACAO);
    }

    @Test
    void iniciarExecucaoPublicaExecucaoIniciadaETransicao() {
        OrdemDeServico os = existente(StatusOS.AGUARDANDO_EXECUCAO);

        OrdemDeServico saved = service.iniciarExecucao(new IniciarExecucaoCommand(os.getId(), MECANICO, "Iniciando"));

        assertThat(saved.getStatus()).isEqualTo(StatusOS.EM_EXECUCAO);
        assertThat(evento(OSExecucaoIniciadaEvent.class).mecanicoUuid()).isEqualTo(MECANICO);
        assertThat(evento(OsTransitionedEvent.class).statusNovo()).isEqualTo(StatusOS.EM_EXECUCAO);
    }

    @Test
    void transicaoInvalidaDaApiResponde409SemEventos() {
        OrdemDeServico os = existente(StatusOS.AGUARDANDO_EXECUCAO);

        assertThatThrownBy(() -> service.iniciarDiagnostico(os.getId()))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(409);
        verifyNoInteractions(eventPublisher);
        verifyNoInteractions(historico);
    }

    // ───────────── cancelamento ─────────────

    @Test
    void cancelaOsEmExecucaoPublicaOSCancelada() {
        OrdemDeServico os = existente(StatusOS.EM_EXECUCAO);

        OrdemDeServico saved = service.cancelar(new CancelarOSCommand(os.getId(), "Cliente desistiu"));

        assertThat(saved.getStatus()).isEqualTo(StatusOS.CANCELADA);
        OSCanceladaEvent ev = evento(OSCanceladaEvent.class);
        assertThat(ev.orcamentoUuid()).isEqualTo(ORCAMENTO);
        assertThat(ev.motivo()).isEqualTo("Cliente desistiu");
        StatusHistorico h = historicoGravado();
        assertThat(h.statusAnterior()).isEqualTo(StatusOS.EM_EXECUCAO);
        assertThat(h.perfil()).isEqualTo("RECEPCIONISTA");
        assertThat(h.eventId()).isNull();
    }

    @Test
    void cancelarOsFinalizadaResponde409ComMensagemDoErr051() {
        OrdemDeServico os = existente(StatusOS.FINALIZADA);

        assertThatThrownBy(() -> service.cancelar(new CancelarOSCommand(os.getId(), "x")))
                .isInstanceOf(AppException.class)
                .hasMessageContaining("Finalizada não pode ser cancelada")
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(409);
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void cancelarSemMotivoResponde400() {
        OrdemDeServico os = existente(StatusOS.EM_EXECUCAO);

        assertThatThrownBy(() -> service.cancelar(new CancelarOSCommand(os.getId(), " ")))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(400);
    }

    // ───────────── entrega ─────────────

    @Test
    void entregarOsCanceladaComEntregaNaoLiberadaVaiAEntregueEPublicaOSEntregue() {
        OrdemDeServico os = existente(StatusOS.EM_EXECUCAO);
        os.cancelar("desistiu");

        OrdemDeServico saved = service.entregar(new EntregarOSCommand(os.getId(), "Cliente"));

        assertThat(saved.getStatus()).isEqualTo(StatusOS.ENTREGUE);
        assertThat(saved.getStatusEntrega()).isEqualTo(StatusEntrega.ENTREGUE);
        assertThat(evento(OSEntregueEvent.class).recebidoPor()).isEqualTo("Cliente");
        OsTransitionedEvent transicao = evento(OsTransitionedEvent.class);
        assertThat(transicao.statusAnterior()).isEqualTo(StatusOS.CANCELADA);
        assertThat(transicao.statusNovo()).isEqualTo(StatusOS.ENTREGUE);
    }

    @Test
    void entregarFinalizadaNaoLiberadaResponde409() {
        OrdemDeServico os = existente(StatusOS.FINALIZADA);

        assertThatThrownBy(() -> service.entregar(new EntregarOSCommand(os.getId(), "Maria")))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(409);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void entregarFinalizadaLiberadaVaiAEntregue() {
        OrdemDeServico os = existente(StatusOS.FINALIZADA);
        os.aplicarPagamentoConfirmado(true);

        assertThat(service.entregar(new EntregarOSCommand(os.getId(), "Maria")).getStatus())
                .isEqualTo(StatusOS.ENTREGUE);
    }

    // ───────────── ExecucaoFinalizada ─────────────

    @Test
    void execucaoFinalizadaFinalizaAOsEPublicaOSFinalizadaComHistoricoDoSistema() {
        OrdemDeServico os = existente(StatusOS.EM_EXECUCAO);
        UUID eventId = UUID.randomUUID();

        service.finalizarPorExecucao(new ExecucaoFinalizadaCommand(eventId, os.getId(), LocalDateTime.now(), "ok"));

        verify(repository).save(os);
        assertThat(os.getStatus()).isEqualTo(StatusOS.FINALIZADA);
        OSFinalizadaEvent ev = evento(OSFinalizadaEvent.class);
        assertThat(ev.clienteUuid()).isEqualTo(CLIENTE);
        assertThat(ev.orcamentoUuid()).isEqualTo(ORCAMENTO);
        assertThat(ev.valorTotal()).isEqualByComparingTo("280.00");
        StatusHistorico h = historicoGravado();
        assertThat(h.perfil()).isEqualTo("SISTEMA");
        assertThat(h.eventId()).isEqualTo(eventId);
        assertThat(h.statusAnterior()).isEqualTo(StatusOS.EM_EXECUCAO);
        assertThat(evento(OsTransitionedEvent.class).perfil()).isEqualTo("SISTEMA");
    }

    @Test
    void reenvioDeExecucaoFinalizadaEmOsJaFinalizadaOuEntregueNaoTemEfeito() {
        OrdemDeServico finalizada = existente(StatusOS.FINALIZADA);
        service.finalizarPorExecucao(new ExecucaoFinalizadaCommand(UUID.randomUUID(), finalizada.getId(), null, null));

        OrdemDeServico entregue = existente(StatusOS.FINALIZADA);
        entregue.aplicarPagamentoConfirmado(true);
        entregue.entregar("Maria");
        service.finalizarPorExecucao(new ExecucaoFinalizadaCommand(UUID.randomUUID(), entregue.getId(), null, null));

        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void execucaoFinalizadaEmOsCanceladaEIgnorada() {
        OrdemDeServico os = existente(StatusOS.EM_EXECUCAO);
        os.cancelar("x");

        service.finalizarPorExecucao(new ExecucaoFinalizadaCommand(UUID.randomUUID(), os.getId(), null, null));

        assertThat(os.getStatus()).isEqualTo(StatusOS.CANCELADA);
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    // ───────────── Orçamento ─────────────

    @Test
    void orcamentoGeradoLigaOOrcamentoVigenteEOrcamentoRefeitoSubstituiOAnterior() {
        OrdemDeServico os = existente(StatusOS.EM_DIAGNOSTICO);
        os.finalizarDiagnostico();
        UUID novo = UUID.randomUUID();

        service.registrarOrcamentoGerado(new OrcamentoGeradoCommand(
                UUID.randomUUID(), os.getId(), ORCAMENTO, TipoOrcamento.INICIAL, null, null));
        assertThat(os.getOrcamentoUuid()).isEqualTo(ORCAMENTO);

        service.registrarOrcamentoGerado(new OrcamentoGeradoCommand(
                UUID.randomUUID(), os.getId(), novo, TipoOrcamento.INICIAL, ORCAMENTO, List.of()));
        assertThat(os.getOrcamentoUuid()).isEqualTo(novo);
        verify(repository, org.mockito.Mockito.times(2)).save(os);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void orcamentoGeradoForaDeAguardandoAprovacaoEIgnorado() {
        OrdemDeServico os = existente(StatusOS.EM_EXECUCAO);

        service.registrarOrcamentoGerado(new OrcamentoGeradoCommand(
                UUID.randomUUID(), os.getId(), UUID.randomUUID(), TipoOrcamento.INICIAL, null, null));

        assertThat(os.getOrcamentoUuid()).isEqualTo(ORCAMENTO);
        verify(repository, never()).save(any());
    }

    private OrcamentoGeradoCommand adendoGerado(UUID osUuid) {
        return new OrcamentoGeradoCommand(UUID.randomUUID(), osUuid, ADENDO, TipoOrcamento.ADENDO, null,
                List.of(new OrcamentoGeradoCommand.ItemOrcamento(
                        UUID.randomUUID(), TipoItemOs.PECA, "Disco", new BigDecimal("50.00"), 2L)));
    }

    @Test
    void adendoGeradoGuardaOsItensForaDoEscopoSoComOsEmExecucao() {
        OrdemDeServico os = existente(StatusOS.EM_EXECUCAO);

        service.registrarOrcamentoGerado(adendoGerado(os.getId()));

        assertThat(os.getTodosItens()).hasSize(3);
        assertThat(os.getItens()).hasSize(2);
        assertThat(os.getOrcamentoUuid()).isEqualTo(ORCAMENTO);

        OrdemDeServico aguardando = existente(StatusOS.AGUARDANDO_EXECUCAO);
        service.registrarOrcamentoGerado(adendoGerado(aguardando.getId()));
        assertThat(aguardando.getTodosItens()).hasSize(2);
    }

    @Test
    void orcamentoInicialAprovadoLevaAAguardandoExecucaoEPublicaReservaDasPecas() {
        OrdemDeServico os = existente(StatusOS.AGUARDANDO_APROVACAO);
        UUID eventId = UUID.randomUUID();

        service.registrarOrcamentoAprovado(new DecisaoOrcamentoCommand(
                eventId, os.getId(), ORCAMENTO, TipoOrcamento.INICIAL, null));

        assertThat(os.getStatus()).isEqualTo(StatusOS.AGUARDANDO_EXECUCAO);
        ReservaPecasSolicitadaEvent reserva = evento(ReservaPecasSolicitadaEvent.class);
        assertThat(reserva.orcamentoUuid()).isEqualTo(ORCAMENTO);
        assertThat(reserva.tipo()).isEqualTo(TipoOrcamento.INICIAL);
        assertThat(reserva.itens()).containsExactly(new ReservaPecasSolicitadaEvent.PecaReserva(PECA, 2));
        StatusHistorico h = historicoGravado();
        assertThat(h.perfil()).isEqualTo("SISTEMA");
        assertThat(h.eventId()).isEqualTo(eventId);
        assertThat(evento(OsTransitionedEvent.class).statusNovo()).isEqualTo(StatusOS.AGUARDANDO_EXECUCAO);
    }

    @Test
    void aprovacaoSemPecasNaoPublicaReserva() {
        OrdemDeServico os = OrdemDeServico.create(CLIENTE, VEICULO, "x");
        os.adicionarItem(servico());
        os.iniciarDiagnostico();
        os.finalizarDiagnostico();
        when(repository.findById(os.getId())).thenReturn(Optional.of(os));

        service.registrarOrcamentoAprovado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), os.getId(), ORCAMENTO, TipoOrcamento.INICIAL, null));

        assertThat(publicou(ReservaPecasSolicitadaEvent.class)).isFalse();
        assertThat(os.getStatus()).isEqualTo(StatusOS.AGUARDANDO_EXECUCAO);
    }

    @Test
    void reenvioDeAprovacaoJaAplicadaNaoTemEfeito() {
        OrdemDeServico os = existente(StatusOS.AGUARDANDO_EXECUCAO);

        service.registrarOrcamentoAprovado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), os.getId(), ORCAMENTO, TipoOrcamento.INICIAL, null));

        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void aprovacaoEmStatusIncompativelEIgnorada() {
        OrdemDeServico os = existente(StatusOS.EM_EXECUCAO);

        service.registrarOrcamentoAprovado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), os.getId(), UUID.randomUUID(), TipoOrcamento.INICIAL, null));

        assertThat(os.getStatus()).isEqualTo(StatusOS.EM_EXECUCAO);
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void aprovacaoDeOrcamentoQueNaoEOVigenteEIgnorada() {
        OrdemDeServico os = existente(StatusOS.AGUARDANDO_APROVACAO);

        service.registrarOrcamentoAprovado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), os.getId(), UUID.randomUUID(), TipoOrcamento.INICIAL, null));

        assertThat(os.getStatus()).isEqualTo(StatusOS.AGUARDANDO_APROVACAO);
        assertThat(os.getOrcamentoUuid()).isEqualTo(ORCAMENTO);
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void aprovacaoDeAdendoEReservaRecusadaForaDeEstadoSaoIgnoradas() {
        OrdemDeServico os = existente(StatusOS.FINALIZADA);

        service.registrarOrcamentoAprovado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), os.getId(), ADENDO, TipoOrcamento.ADENDO, null));
        service.compensarReservaRecusada(new ReservaPecasRecusadaCommand(
                UUID.randomUUID(), os.getId(), ORCAMENTO, TipoOrcamento.INICIAL, List.of()));

        assertThat(os.getStatus()).isEqualTo(StatusOS.FINALIZADA);
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void adendoAprovadoEntraNoEscopoReservaSoAsPecasDoAdendoEMantemEmExecucao() {
        OrdemDeServico os = existente(StatusOS.EM_EXECUCAO);
        service.registrarOrcamentoGerado(adendoGerado(os.getId()));

        service.registrarOrcamentoAprovado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), os.getId(), ADENDO, TipoOrcamento.ADENDO, null));

        assertThat(os.getStatus()).isEqualTo(StatusOS.EM_EXECUCAO);
        assertThat(os.getItens()).hasSize(3);
        ReservaPecasSolicitadaEvent reserva = evento(ReservaPecasSolicitadaEvent.class);
        assertThat(reserva.tipo()).isEqualTo(TipoOrcamento.ADENDO);
        assertThat(reserva.orcamentoUuid()).isEqualTo(ADENDO);
        assertThat(reserva.itens()).hasSize(1);
        assertThat(reserva.itens().get(0).quantidade()).isEqualTo(2);
        assertThat(publicou(OsTransitionedEvent.class)).isFalse();
        verifyNoInteractions(historico);
    }

    @Test
    void adendoAprovadoDesconhecidoOuJaAplicadoNaoTemEfeito() {
        OrdemDeServico os = existente(StatusOS.EM_EXECUCAO);

        service.registrarOrcamentoAprovado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), os.getId(), ADENDO, TipoOrcamento.ADENDO, null));

        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void orcamentoReprovadoCancelaAOsInicialGuardandoOMotivoEPublicaOSCancelada() {
        OrdemDeServico os = existente(StatusOS.AGUARDANDO_APROVACAO);
        UUID eventId = UUID.randomUUID();

        service.registrarOrcamentoReprovado(new DecisaoOrcamentoCommand(
                eventId, os.getId(), ORCAMENTO, TipoOrcamento.INICIAL, "Muito caro"));

        assertThat(os.getStatus()).isEqualTo(StatusOS.CANCELADA);
        assertThat(os.getMotivoCancelamento()).isEqualTo("Muito caro");
        assertThat(evento(OSCanceladaEvent.class).motivo()).isEqualTo("Muito caro");
        StatusHistorico h = historicoGravado();
        assertThat(h.perfil()).isEqualTo("SISTEMA");
        assertThat(h.eventId()).isEqualTo(eventId);
    }

    @Test
    void reprovacaoSemMotivoUsaMotivoPadraoEExpiracaoCancelaTambem() {
        OrdemDeServico reprovada = existente(StatusOS.AGUARDANDO_APROVACAO);
        service.registrarOrcamentoReprovado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), reprovada.getId(), ORCAMENTO, TipoOrcamento.INICIAL, null));
        assertThat(reprovada.getMotivoCancelamento()).isEqualTo(OrdemDeServicoService.MOTIVO_REPROVADO);

        OrdemDeServico expirada = existente(StatusOS.AGUARDANDO_APROVACAO);
        service.registrarOrcamentoExpirado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), expirada.getId(), ORCAMENTO, TipoOrcamento.INICIAL, " "));
        assertThat(expirada.getStatus()).isEqualTo(StatusOS.CANCELADA);
        assertThat(expirada.getMotivoCancelamento()).isEqualTo(OrdemDeServicoService.MOTIVO_EXPIRADO);
    }

    @Test
    void decisaoDeOrcamentoInicialEmOsJaCanceladaOuForaDeAguardandoAprovacaoEIgnorada() {
        OrdemDeServico cancelada = existente(StatusOS.AGUARDANDO_APROVACAO);
        cancelada.cancelar("já");
        service.registrarOrcamentoExpirado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), cancelada.getId(), ORCAMENTO, TipoOrcamento.INICIAL, null));

        OrdemDeServico emExecucao = existente(StatusOS.EM_EXECUCAO);
        service.registrarOrcamentoReprovado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), emExecucao.getId(), ORCAMENTO, TipoOrcamento.INICIAL, null));
        assertThat(emExecucao.getStatus()).isEqualTo(StatusOS.EM_EXECUCAO);

        OrdemDeServico outroOrcamento = existente(StatusOS.AGUARDANDO_APROVACAO);
        service.registrarOrcamentoExpirado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), outroOrcamento.getId(), UUID.randomUUID(), TipoOrcamento.INICIAL, null));
        assertThat(outroOrcamento.getStatus()).isEqualTo(StatusOS.AGUARDANDO_APROVACAO);

        verifyNoInteractions(eventPublisher);
    }

    @Test
    void adendoReprovadoOuExpiradoRetiraOsItensESegueEmExecucaoSemCancelar() {
        OrdemDeServico os = existente(StatusOS.EM_EXECUCAO);
        service.registrarOrcamentoGerado(adendoGerado(os.getId()));

        service.registrarOrcamentoReprovado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), os.getId(), ADENDO, TipoOrcamento.ADENDO, "não quero"));
        assertThat(os.getTodosItens()).hasSize(2);

        service.registrarOrcamentoExpirado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), os.getId(), ADENDO, TipoOrcamento.ADENDO, null));

        assertThat(os.getStatus()).isEqualTo(StatusOS.EM_EXECUCAO);
        verifyNoInteractions(eventPublisher);
        verifyNoInteractions(historico);
    }

    // ───────────── Pagamento ─────────────

    @Test
    void pagamentoConfirmadoAplicaEntregaLiberadaSemMudarOStatus() {
        OrdemDeServico os = existente(StatusOS.FINALIZADA);

        service.aplicarPagamentoConfirmado(new PagamentoConfirmadoCommand(UUID.randomUUID(), os.getId(), false));
        assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.NAO_LIBERADA);

        service.aplicarPagamentoConfirmado(new PagamentoConfirmadoCommand(UUID.randomUUID(), os.getId(), true));
        assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.LIBERADA_PARA_ENTREGA);
        assertThat(os.getStatus()).isEqualTo(StatusOS.FINALIZADA);
        verifyNoInteractions(eventPublisher);
        verifyNoInteractions(historico);
    }

    @Test
    void pagamentoEstornadoBloqueiaDeNovoAEntrega() {
        OrdemDeServico os = existente(StatusOS.FINALIZADA);
        os.aplicarPagamentoConfirmado(true);

        service.aplicarPagamentoEstornado(new EventoOsCommand(UUID.randomUUID(), os.getId()));

        assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.NAO_LIBERADA);
        assertThatThrownBy(() -> service.entregar(new EntregarOSCommand(os.getId(), "Maria")))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(409);
    }

    // ───────────── CobrancaFalhou ─────────────

    @Test
    void cobrancaFalhouVoltaAOsFinalizadaAoStatusAnteriorDoHistorico() {
        OrdemDeServico os = existente(StatusOS.FINALIZADA);
        when(historico.ultimoStatusAnterior(os.getId(), StatusOS.FINALIZADA))
                .thenReturn(Optional.of(StatusOS.EM_EXECUCAO));
        UUID eventId = UUID.randomUUID();

        service.compensarCobrancaFalhou(new EventoOsCommand(eventId, os.getId()));

        assertThat(os.getStatus()).isEqualTo(StatusOS.EM_EXECUCAO);
        StatusHistorico h = historicoGravado();
        assertThat(h.statusAnterior()).isEqualTo(StatusOS.FINALIZADA);
        assertThat(h.statusNovo()).isEqualTo(StatusOS.EM_EXECUCAO);
        assertThat(h.perfil()).isEqualTo("SISTEMA");
        assertThat(h.eventId()).isEqualTo(eventId);
        OsTransitionedEvent ev = evento(OsTransitionedEvent.class);
        assertThat(ev.statusAnterior()).isEqualTo(StatusOS.FINALIZADA);
        assertThat(ev.statusNovo()).isEqualTo(StatusOS.EM_EXECUCAO);
    }

    @Test
    void cobrancaFalhouSemHistoricoUsaEmExecucaoComoAnterior() {
        OrdemDeServico os = existente(StatusOS.FINALIZADA);
        when(historico.ultimoStatusAnterior(os.getId(), StatusOS.FINALIZADA)).thenReturn(Optional.empty());

        service.compensarCobrancaFalhou(new EventoOsCommand(UUID.randomUUID(), os.getId()));

        assertThat(os.getStatus()).isEqualTo(StatusOS.EM_EXECUCAO);
    }

    @Test
    void cobrancaFalhouIgnoraOsEntregueOuJaCompensada() {
        OrdemDeServico entregue = existente(StatusOS.FINALIZADA);
        entregue.aplicarPagamentoConfirmado(true);
        entregue.entregar("Maria");
        OrdemDeServico compensada = existente(StatusOS.EM_EXECUCAO);

        service.compensarCobrancaFalhou(new EventoOsCommand(UUID.randomUUID(), entregue.getId()));
        service.compensarCobrancaFalhou(new EventoOsCommand(UUID.randomUUID(), compensada.getId()));

        assertThat(entregue.getStatus()).isEqualTo(StatusOS.ENTREGUE);
        assertThat(compensada.getStatus()).isEqualTo(StatusOS.EM_EXECUCAO);
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    // ───────────── ReservaPecasRecusada ─────────────

    @Test
    void reservaRecusadaDoOrcamentoInicialVoltaAAguardandoAprovacaoEPedeNovoOrcamento() {
        OrdemDeServico os = existente(StatusOS.AGUARDANDO_EXECUCAO);
        UUID eventId = UUID.randomUUID();

        service.compensarReservaRecusada(new ReservaPecasRecusadaCommand(eventId, os.getId(), ORCAMENTO,
                TipoOrcamento.INICIAL, List.of(new ReservaPecasRecusadaCommand.ItemRecusado(PECA, "peça inativa"))));

        assertThat(os.getStatus()).isEqualTo(StatusOS.AGUARDANDO_APROVACAO);
        StatusHistorico h = historicoGravado();
        assertThat(h.perfil()).isEqualTo("SISTEMA");
        assertThat(h.eventId()).isEqualTo(eventId);
        assertThat(evento(OsTransitionedEvent.class).statusNovo()).isEqualTo(StatusOS.AGUARDANDO_APROVACAO);
        RefazerOrcamentoSolicitadoEvent refazer = evento(RefazerOrcamentoSolicitadoEvent.class);
        assertThat(refazer.tipo()).isEqualTo(TipoOrcamento.INICIAL);
        assertThat(refazer.orcamentoUuid()).isEqualTo(ORCAMENTO);
        assertThat(refazer.itens())
                .containsExactly(new RefazerOrcamentoSolicitadoEvent.ItemRecusado(PECA, "peça inativa"));
    }

    @Test
    void reservaRecusadaJaCompensadaNaoTemEfeito() {
        OrdemDeServico os = existente(StatusOS.AGUARDANDO_APROVACAO);

        service.compensarReservaRecusada(new ReservaPecasRecusadaCommand(
                UUID.randomUUID(), os.getId(), ORCAMENTO, TipoOrcamento.INICIAL, null));

        verifyNoInteractions(eventPublisher);
        verify(repository, never()).save(any());
    }

    @Test
    void reservaRecusadaDoAdendoMantemEmExecucaoRetiraOsItensEPublicaSoRefazerOrcamento() {
        OrdemDeServico os = existente(StatusOS.EM_EXECUCAO);
        service.registrarOrcamentoGerado(adendoGerado(os.getId()));
        service.registrarOrcamentoAprovado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), os.getId(), ADENDO, TipoOrcamento.ADENDO, null));
        org.mockito.Mockito.clearInvocations(eventPublisher);

        service.compensarReservaRecusada(new ReservaPecasRecusadaCommand(UUID.randomUUID(), os.getId(), ADENDO,
                TipoOrcamento.ADENDO, List.of(new ReservaPecasRecusadaCommand.ItemRecusado(PECA, "inativa"))));

        assertThat(os.getStatus()).isEqualTo(StatusOS.EM_EXECUCAO);
        assertThat(os.getItens()).hasSize(2);
        assertThat(os.getTodosItens()).hasSize(3);
        RefazerOrcamentoSolicitadoEvent refazer = evento(RefazerOrcamentoSolicitadoEvent.class);
        assertThat(refazer.tipo()).isEqualTo(TipoOrcamento.ADENDO);
        assertThat(publicou(OsTransitionedEvent.class)).isFalse();
        verifyNoInteractions(historico);

        service.registrarOrcamentoAprovado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), os.getId(), ADENDO, TipoOrcamento.ADENDO, null));
        assertThat(os.getItens()).hasSize(3);
    }

    @Test
    void reservaRecusadaDeAdendoSemItensNoEscopoOuOsForaDeExecucaoNaoTemEfeito() {
        OrdemDeServico os = existente(StatusOS.EM_EXECUCAO);
        service.compensarReservaRecusada(new ReservaPecasRecusadaCommand(
                UUID.randomUUID(), os.getId(), ADENDO, TipoOrcamento.ADENDO, null));

        OrdemDeServico finalizada = existente(StatusOS.FINALIZADA);
        service.compensarReservaRecusada(new ReservaPecasRecusadaCommand(
                UUID.randomUUID(), finalizada.getId(), ADENDO, TipoOrcamento.ADENDO, null));

        verifyNoInteractions(eventPublisher);
    }

    // ───────────── Consultas ─────────────

    @Test
    void detalharTrazOsEHistorico() {
        OrdemDeServico os = existente(StatusOS.EM_EXECUCAO);
        var linha = new StatusHistorico(os.getId(), null, StatusOS.RECEBIDA, "u", "RECEPCIONISTA",
                LocalDateTime.now(), null, "OS criada");
        when(historico.listarPorOs(os.getId())).thenReturn(List.of(linha));

        var detalhe = service.detalhar(os.getId());

        assertThat(detalhe.os()).isSameAs(os);
        assertThat(detalhe.historico()).containsExactly(linha);
    }

    @Test
    void consultasDelegamAoRepositorio() {
        LocalDateTime inicio = LocalDateTime.now().minusDays(1);
        LocalDateTime fim = LocalDateTime.now();
        when(repository.findAll(0, 10, "createdAt")).thenReturn(List.of());
        when(repository.countAll()).thenReturn(7L);
        when(repository.findAllWithFilters(StatusOS.RECEBIDA, CLIENTE, VEICULO, inicio, fim, 0, 10))
                .thenReturn(List.of());
        when(repository.countAllWithFilters(StatusOS.RECEBIDA, CLIENTE, VEICULO, inicio, fim)).thenReturn(3L);
        when(repository.calcularTempoMedioExecucao(inicio, fim)).thenReturn(Optional.of(90.0));
        when(repository.calcularTempoMedioPorMecanico(inicio, fim)).thenReturn(Map.of(MECANICO, 90.0));

        assertThat(service.findAll(0, 10, "createdAt")).isEmpty();
        assertThat(service.countAll()).isEqualTo(7L);
        assertThat(service.findAllWithFilters(StatusOS.RECEBIDA, CLIENTE, VEICULO, inicio, fim, 0, 10)).isEmpty();
        assertThat(service.countAllWithFilters(StatusOS.RECEBIDA, CLIENTE, VEICULO, inicio, fim)).isEqualTo(3L);
        assertThat(service.calcularTempoMedioExecucao(inicio, fim)).contains(90.0);
        assertThat(service.calcularTempoMedioPorMecanico(inicio, fim)).containsEntry(MECANICO, 90.0);
    }

    @Test
    void contarNaoEncerradasExigeClienteOuPeca() {
        when(repository.contarNaoEncerradas(CLIENTE, null)).thenReturn(2L);

        assertThat(service.contarNaoEncerradas(CLIENTE, null)).isEqualTo(2L);
        assertThatThrownBy(() -> service.contarNaoEncerradas(null, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(400);
    }
}

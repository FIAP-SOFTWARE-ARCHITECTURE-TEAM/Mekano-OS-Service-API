package com.fiap.mekano.os.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fiap.mekano.os.domain.exception.AppException;

class OrdemDeServicoTest {

    private static final UUID CLIENTE = UUID.randomUUID();
    private static final UUID VEICULO = UUID.randomUUID();
    private static final UUID MECANICO = UUID.randomUUID();
    private static final UUID ORCAMENTO = UUID.randomUUID();
    private static final UUID ADENDO = UUID.randomUUID();

    private static OrdemDeServico nova() {
        return OrdemDeServico.create(CLIENTE, VEICULO, "  Barulho no motor ");
    }

    private static ItemOs item(String desc, String valor, long qtd) {
        return ItemOs.create(UUID.randomUUID(), TipoItemOs.PECA, desc, new BigDecimal(valor), qtd);
    }

    private static OrdemDeServico emDiagnosticoComItem() {
        OrdemDeServico os = nova();
        os.iniciarDiagnostico();
        os.adicionarItem(item("Pastilha", "100.00", 1));
        return os;
    }

    private static OrdemDeServico aguardandoAprovacao() {
        OrdemDeServico os = emDiagnosticoComItem();
        os.finalizarDiagnostico();
        return os;
    }

    private static OrdemDeServico aguardandoExecucao() {
        OrdemDeServico os = aguardandoAprovacao();
        os.registrarAprovacaoOrcamento(ORCAMENTO);
        return os;
    }

    private static OrdemDeServico emExecucao() {
        OrdemDeServico os = aguardandoExecucao();
        os.iniciarExecucao(MECANICO, "ok");
        return os;
    }

    private static OrdemDeServico finalizada() {
        OrdemDeServico os = emExecucao();
        os.finalizarExecucao(null, "pronto");
        return os;
    }

    private static void assertStatus(Runnable r, int status) {
        assertThatThrownBy(r::run).isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(status);
    }

    // ── criação ──

    @Test
    void createIniciaRecebidaEntregaNaoLiberada() {
        OrdemDeServico os = nova();

        assertThat(os.getId()).isNotNull();
        assertThat(os.getStatus()).isEqualTo(StatusOS.RECEBIDA);
        assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.NAO_LIBERADA);
        assertThat(os.getDescricaoProblema()).isEqualTo("Barulho no motor");
        assertThat(os.getVersion()).isZero();
        assertThat(os.getItens()).isEmpty();
        assertThat(os.getCreatedAt()).isNotNull();
    }

    @Test
    void createValidaObrigatorios() {
        assertStatus(() -> OrdemDeServico.create(null, VEICULO, "x"), 400);
        assertStatus(() -> OrdemDeServico.create(CLIENTE, null, "x"), 400);
        assertStatus(() -> OrdemDeServico.create(CLIENTE, VEICULO, " "), 400);
        assertStatus(() -> OrdemDeServico.create(CLIENTE, VEICULO, null), 400);
    }

    @Test
    void reconstitutePreservaDadosEAplicaDefaults() {
        UUID id = UUID.randomUUID();
        LocalDateTime criado = LocalDateTime.of(2026, 5, 1, 8, 0);
        ItemOs it = item("x", "1", 1);

        OrdemDeServico os = OrdemDeServico.reconstitute(id, CLIENTE, VEICULO, "desc", StatusOS.EM_EXECUCAO,
                null, null, ORCAMENTO, criado, MECANICO, criado, null, "obs", null, null, criado, 3L, List.of(it));

        assertThat(os.getId()).isEqualTo(id);
        assertThat(os.getStatus()).isEqualTo(StatusOS.EM_EXECUCAO);
        assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.NAO_LIBERADA);
        assertThat(os.getVersion()).isEqualTo(3L);
        assertThat(os.getCreatedAt()).isEqualTo(criado);
        assertThat(os.getItens()).containsExactly(it);
        assertThat(OrdemDeServico.reconstitute(id, CLIENTE, VEICULO, "d", StatusOS.RECEBIDA, null, null, null,
                null, null, null, null, null, null, null, criado, 0L, null).getItens()).isEmpty();
        assertThat(os.copy().getTodosItens()).containsExactly(it);
    }

    // ── atualização e itens ──

    @Test
    void atualizarSoEmRecebidaSenaoConflito() {
        OrdemDeServico os = nova();
        UUID outroCliente = UUID.randomUUID();
        os.atualizar(outroCliente, VEICULO, " nova descrição ");

        assertThat(os.getClienteUuid()).isEqualTo(outroCliente);
        assertThat(os.getDescricaoProblema()).isEqualTo("nova descrição");
        assertStatus(() -> os.atualizar(null, VEICULO, "x"), 400);

        os.iniciarDiagnostico();
        assertStatus(() -> os.atualizar(CLIENTE, VEICULO, "x"), 409);
    }

    @Test
    void itensEditaveisEmRecebidaEDiagnosticoCalculamTotal() {
        OrdemDeServico os = nova();
        os.adicionarItem(item("A", "10.00", 2));
        os.iniciarDiagnostico();
        os.adicionarItem(item("B", "5.50", 1));

        assertThat(os.getItens()).hasSize(2);
        assertThat(os.getValorTotalItens()).isEqualByComparingTo("25.50");

        os.substituirItens(List.of(item("C", "1.00", 3)));
        assertThat(os.getItens()).hasSize(1);
        os.substituirItens(null);
        assertThat(os.getItens()).isEmpty();
        assertStatus(() -> os.adicionarItem(null), 400);
        assertStatus(() -> os.substituirItens(java.util.Arrays.asList(item("D", "1", 1), null)), 400);
        assertThatThrownBy(() -> os.getItens().add(item("E", "1", 1))).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> os.getTodosItens().add(item("E", "1", 1)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void itensNaoEditaveisAposDiagnosticoSaoConflito() {
        OrdemDeServico os = aguardandoAprovacao();
        assertStatus(() -> os.adicionarItem(item("X", "1", 1)), 409);
        assertStatus(() -> os.substituirItens(List.of()), 409);
    }

    // ── ciclo de vida ──

    @Test
    void cicloFelizAteEntregue() {
        OrdemDeServico os = nova();
        os.iniciarDiagnostico();
        os.adicionarItem(item("Pastilha", "100.00", 2));
        os.finalizarDiagnostico();
        assertThat(os.getStatus()).isEqualTo(StatusOS.AGUARDANDO_APROVACAO);

        os.registrarOrcamentoGerado(ORCAMENTO);
        os.registrarAprovacaoOrcamento(ORCAMENTO);
        assertThat(os.getStatus()).isEqualTo(StatusOS.AGUARDANDO_EXECUCAO);
        assertThat(os.getOrcamentoUuid()).isEqualTo(ORCAMENTO);
        assertThat(os.getDataAprovacao()).isNotNull();

        os.iniciarExecucao(MECANICO, "  iniciando ");
        assertThat(os.getStatus()).isEqualTo(StatusOS.EM_EXECUCAO);
        assertThat(os.getObservacaoExecucao()).isEqualTo("iniciando");

        LocalDateTime fim = LocalDateTime.of(2026, 12, 12, 17, 30);
        os.finalizarExecucao(fim, "freio testado");
        assertThat(os.getStatus()).isEqualTo(StatusOS.FINALIZADA);
        assertThat(os.getExecucaoFinalizadaEm()).isEqualTo(fim);
        assertThat(os.getObservacaoExecucao()).isEqualTo("freio testado");

        os.aplicarPagamentoConfirmado(true);
        assertThat(os.getStatus()).isEqualTo(StatusOS.FINALIZADA);
        assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.LIBERADA_PARA_ENTREGA);

        os.entregar("  Maria ");
        assertThat(os.getStatus()).isEqualTo(StatusOS.ENTREGUE);
        assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.ENTREGUE);
        assertThat(os.getRecebidoPor()).isEqualTo("Maria");
        assertThat(os.getEntregueEm()).isNotNull();
    }

    @Test
    void finalizarDiagnosticoExigeItens() {
        OrdemDeServico os = nova();
        os.iniciarDiagnostico();
        assertStatus(os::finalizarDiagnostico, 422);
    }

    @Test
    void transicaoInvalidaResponde409() {
        assertStatus(() -> nova().finalizarDiagnostico(), 409);
        assertStatus(() -> nova().iniciarExecucao(MECANICO, null), 409);
        assertStatus(() -> nova().registrarAprovacaoOrcamento(ORCAMENTO), 409);
        assertStatus(() -> nova().finalizarExecucao(null, null), 409);
        assertStatus(() -> emExecucao().iniciarDiagnostico(), 409);
    }

    @Test
    void aprovacaoEExecucaoExigemDados() {
        assertStatus(() -> aguardandoAprovacao().registrarAprovacaoOrcamento(null), 400);
        assertStatus(() -> aguardandoAprovacao().registrarOrcamentoGerado(null), 400);
        assertStatus(() -> aguardandoExecucao().iniciarExecucao(null, null), 400);
    }

    // ── cancelamento (RN-001, RN-002) ──

    @Test
    void cancelaEmQualquerStatusAteEmExecucaoSemMexerNaEntrega() {
        for (OrdemDeServico os : List.of(nova(), emDiagnosticoComItem(), aguardandoAprovacao(),
                aguardandoExecucao(), emExecucao())) {
            os.cancelar("  Desistência ");
            assertThat(os.getStatus()).isEqualTo(StatusOS.CANCELADA);
            assertThat(os.getMotivoCancelamento()).isEqualTo("Desistência");
            assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.NAO_LIBERADA);
        }
    }

    @Test
    void cancelamentoExigeMotivo() {
        assertStatus(() -> nova().cancelar(" "), 400);
        assertStatus(() -> nova().cancelar(null), 400);
    }

    @Test
    void finalizadaNaoCancelaComMensagemDoErr051() {
        OrdemDeServico os = finalizada();
        assertThatThrownBy(() -> os.cancelar("tarde demais"))
                .isInstanceOf(AppException.class)
                .hasMessageContaining("Finalizada não pode ser cancelada")
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(409);
        assertThat(os.getStatus()).isEqualTo(StatusOS.FINALIZADA);
    }

    @Test
    void entregueECanceladaNaoCancelamDeNovo() {
        OrdemDeServico entregue = finalizada();
        entregue.aplicarPagamentoConfirmado(true);
        entregue.entregar("João");
        assertStatus(() -> entregue.cancelar("x"), 409);

        OrdemDeServico cancelada = nova();
        cancelada.cancelar("x");
        assertStatus(() -> cancelada.cancelar("y"), 409);
    }

    // ── entrega (RN-003, RN-024, RN-026) ──

    @Test
    void canceladaVaiAEntregueMesmoComEntregaNaoLiberada() {
        OrdemDeServico os = emExecucao();
        os.cancelar("cliente desistiu");
        assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.NAO_LIBERADA);

        os.entregar("Cliente");

        assertThat(os.getStatus()).isEqualTo(StatusOS.ENTREGUE);
        assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.ENTREGUE);
        assertThat(os.getRecebidoPor()).isEqualTo("Cliente");
    }

    @Test
    void finalizadaComEntregaNaoLiberadaRespondeConflitoDoErr053() {
        OrdemDeServico os = finalizada();
        assertThatThrownBy(() -> os.entregar("Maria"))
                .isInstanceOf(AppException.class)
                .hasMessageContaining("Entrega bloqueada")
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(409);
        assertThat(os.getStatus()).isEqualTo(StatusOS.FINALIZADA);
    }

    @Test
    void entregarExigeRecebedorEStatusValido() {
        OrdemDeServico finalizada = finalizada();
        finalizada.aplicarPagamentoConfirmado(true);
        assertStatus(() -> finalizada.entregar(" "), 400);
        assertStatus(() -> finalizada.entregar(null), 400);
        assertStatus(() -> nova().entregar("Maria"), 409);
        assertStatus(() -> emExecucao().entregar("Maria"), 409);
    }

    @Test
    void entregarOsJaEntregueRespondeConflito() {
        OrdemDeServico os = finalizada();
        os.aplicarPagamentoConfirmado(true);
        os.entregar("Maria");
        assertStatus(() -> os.entregar("Maria"), 409);
    }

    @Test
    void pagamentoAplicaApenasOEntregaLiberadaInformadoSemMudarOStatus() {
        OrdemDeServico os = emExecucao();

        os.aplicarPagamentoConfirmado(false);
        assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.NAO_LIBERADA);
        assertThat(os.getStatus()).isEqualTo(StatusOS.EM_EXECUCAO);

        os.aplicarPagamentoConfirmado(true);
        assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.LIBERADA_PARA_ENTREGA);
        assertThat(os.getStatus()).isEqualTo(StatusOS.EM_EXECUCAO);

        os.aplicarPagamentoConfirmado(false);
        assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.NAO_LIBERADA);
    }

    @Test
    void estornoBloqueiaDeNovoAEntregaMasNaoMexeEmOsEntregue() {
        OrdemDeServico os = finalizada();
        os.aplicarPagamentoConfirmado(true);
        os.aplicarPagamentoEstornado();
        assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.NAO_LIBERADA);
        assertStatus(() -> os.entregar("Maria"), 409);

        os.aplicarPagamentoEstornado();
        assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.NAO_LIBERADA);

        os.aplicarPagamentoConfirmado(true);
        os.entregar("Maria");
        os.aplicarPagamentoEstornado();
        os.aplicarPagamentoConfirmado(false);
        assertThat(os.getStatusEntrega()).isEqualTo(StatusEntrega.ENTREGUE);
    }

    // ── compensações (RN-014, RN-043) ──

    @Test
    void falhaDeCobrancaVoltaDeFinalizadaParaEmExecucao() {
        OrdemDeServico os = finalizada();

        os.reverterFinalizacao(StatusOS.EM_EXECUCAO);

        assertThat(os.getStatus()).isEqualTo(StatusOS.EM_EXECUCAO);
        assertThat(os.getExecucaoFinalizadaEm()).isNull();
        os.finalizarExecucao(null, "de novo");
        assertThat(os.getStatus()).isEqualTo(StatusOS.FINALIZADA);
    }

    @Test
    void reverterSoValeParaFinalizadaEParaEmExecucao() {
        assertStatus(() -> emExecucao().reverterFinalizacao(StatusOS.EM_EXECUCAO), 409);
        assertStatus(() -> finalizada().reverterFinalizacao(StatusOS.RECEBIDA), 409);
        OrdemDeServico entregue = finalizada();
        entregue.aplicarPagamentoConfirmado(true);
        entregue.entregar("Maria");
        assertStatus(() -> entregue.reverterFinalizacao(StatusOS.EM_EXECUCAO), 409);
    }

    @Test
    void reservaRecusadaVoltaDeAguardandoExecucaoParaAguardandoAprovacao() {
        OrdemDeServico os = aguardandoExecucao();

        os.voltarParaAguardandoAprovacao();

        assertThat(os.getStatus()).isEqualTo(StatusOS.AGUARDANDO_APROVACAO);
        assertThat(os.getDataAprovacao()).isNull();
        os.registrarAprovacaoOrcamento(UUID.randomUUID());
        assertThat(os.getStatus()).isEqualTo(StatusOS.AGUARDANDO_EXECUCAO);
        assertStatus(() -> emExecucao().voltarParaAguardandoAprovacao(), 409);
    }

    // ── adendos (RN-020) ──

    private static ItemOs itemDeAdendo(UUID adendo, String valor) {
        return ItemOs.paraAdendo(adendo, UUID.randomUUID(), TipoItemOs.PECA, "Disco", new BigDecimal(valor), 2L);
    }

    @Test
    void adendoFicaForaDoEscopoAteAprovarERetiraPelaOrigem() {
        OrdemDeServico os = emExecucao();
        BigDecimal totalOriginal = os.getValorTotalItens();

        os.receberAdendo(ADENDO, List.of(itemDeAdendo(ADENDO, "50.00")));
        assertThat(os.getItens()).hasSize(1);
        assertThat(os.getTodosItens()).hasSize(2);
        assertThat(os.getValorTotalItens()).isEqualByComparingTo(totalOriginal);

        List<ItemOs> aprovados = os.aprovarAdendo(ADENDO);
        assertThat(aprovados).hasSize(1);
        assertThat(os.getItens()).hasSize(2);
        assertThat(os.getValorTotalItens()).isEqualByComparingTo(totalOriginal.add(new BigDecimal("100.00")));
        assertThat(os.aprovarAdendo(ADENDO)).isEmpty();
        assertThat(os.getStatus()).isEqualTo(StatusOS.EM_EXECUCAO);

        assertThat(os.devolverAdendoAPendente(ADENDO)).isTrue();
        assertThat(os.getItens()).hasSize(1);
        assertThat(os.devolverAdendoAPendente(ADENDO)).isFalse();
        assertThat(os.aprovarAdendo(ADENDO)).hasSize(1);

        assertThat(os.descartarAdendo(ADENDO)).isTrue();
        assertThat(os.getTodosItens()).hasSize(1);
        assertThat(os.descartarAdendo(ADENDO)).isFalse();
    }

    @Test
    void reenvioDoAdendoSubstituiOsItensDaMesmaOrigem() {
        OrdemDeServico os = emExecucao();
        os.receberAdendo(ADENDO, List.of(itemDeAdendo(ADENDO, "50.00")));
        os.receberAdendo(ADENDO, List.of(itemDeAdendo(ADENDO, "70.00"), itemDeAdendo(ADENDO, "10.00")));

        assertThat(os.getTodosItens()).hasSize(3);
        os.receberAdendo(UUID.randomUUID(), null);
        assertThat(os.getTodosItens()).hasSize(3);
    }

    @Test
    void adendoSoVaiParaOsEmExecucao() {
        assertStatus(() -> aguardandoExecucao().receberAdendo(ADENDO, List.of()), 409);
        assertStatus(() -> finalizada().aprovarAdendo(ADENDO), 409);
    }

    @Test
    void pecasDoOrcamentoInicialIgnoramServicosEItensDeAdendo() {
        OrdemDeServico os = nova();
        os.adicionarItem(item("Peça", "10.00", 1));
        os.adicionarItem(ItemOs.create(UUID.randomUUID(), TipoItemOs.SERVICO, "Mão de obra", BigDecimal.TEN, 1L));
        os.iniciarDiagnostico();
        os.finalizarDiagnostico();
        os.registrarAprovacaoOrcamento(ORCAMENTO);
        os.iniciarExecucao(MECANICO, null);
        os.receberAdendo(ADENDO, List.of(itemDeAdendo(ADENDO, "5.00")));
        os.aprovarAdendo(ADENDO);

        assertThat(os.pecasDoOrcamentoInicial()).hasSize(1);
        assertThat(os.pecasDoOrcamentoInicial().get(0).getDescricao()).isEqualTo("Peça");
    }
}

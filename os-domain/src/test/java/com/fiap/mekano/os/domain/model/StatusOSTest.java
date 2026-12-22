package com.fiap.mekano.os.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class StatusOSTest {

    @Test
    void fluxoFelizEPermitido() {
        assertThat(StatusOS.RECEBIDA.podeTransicionarPara(StatusOS.EM_DIAGNOSTICO)).isTrue();
        assertThat(StatusOS.EM_DIAGNOSTICO.podeTransicionarPara(StatusOS.AGUARDANDO_APROVACAO)).isTrue();
        assertThat(StatusOS.AGUARDANDO_APROVACAO.podeTransicionarPara(StatusOS.AGUARDANDO_EXECUCAO)).isTrue();
        assertThat(StatusOS.AGUARDANDO_EXECUCAO.podeTransicionarPara(StatusOS.EM_EXECUCAO)).isTrue();
        assertThat(StatusOS.EM_EXECUCAO.podeTransicionarPara(StatusOS.FINALIZADA)).isTrue();
        assertThat(StatusOS.FINALIZADA.podeTransicionarPara(StatusOS.ENTREGUE)).isTrue();
    }

    @Test
    void entregueEOUnicoTerminalECanceladaAindaPodeSerEntregue() {
        assertThat(StatusOS.ENTREGUE.isTerminal()).isTrue();
        assertThat(StatusOS.CANCELADA.isTerminal()).isFalse();
        for (StatusOS destino : StatusOS.values()) {
            assertThat(StatusOS.ENTREGUE.podeTransicionarPara(destino)).isFalse();
        }
        assertThat(StatusOS.CANCELADA.podeTransicionarPara(StatusOS.ENTREGUE)).isTrue();
        assertThat(StatusOS.CANCELADA.podeTransicionarPara(StatusOS.EM_EXECUCAO)).isFalse();
    }

    @Test
    void encerradasSaoEntregueECancelada() {
        for (StatusOS status : StatusOS.values()) {
            boolean esperado = status == StatusOS.ENTREGUE || status == StatusOS.CANCELADA;
            assertThat(status.isEncerrada()).isEqualTo(esperado);
        }
    }

    @ParameterizedTest
    @EnumSource(value = StatusOS.class, names = {"RECEBIDA", "EM_DIAGNOSTICO", "AGUARDANDO_APROVACAO",
            "AGUARDANDO_EXECUCAO", "EM_EXECUCAO"})
    void podeCancelarAteEmExecucao(StatusOS origem) {
        assertThat(origem.podeTransicionarPara(StatusOS.CANCELADA)).isTrue();
    }

    @Test
    void finalizadaNaoPodeSerCancelada() {
        assertThat(StatusOS.FINALIZADA.podeTransicionarPara(StatusOS.CANCELADA)).isFalse();
    }

    @Test
    void compensacoesPorEventoSaoPermitidas() {
        assertThat(StatusOS.FINALIZADA.podeTransicionarPara(StatusOS.EM_EXECUCAO)).isTrue();
        assertThat(StatusOS.AGUARDANDO_EXECUCAO.podeTransicionarPara(StatusOS.AGUARDANDO_APROVACAO)).isTrue();
    }

    @Test
    void naoPermitePularEtapas() {
        assertThat(StatusOS.RECEBIDA.podeTransicionarPara(StatusOS.EM_EXECUCAO)).isFalse();
        assertThat(StatusOS.EM_DIAGNOSTICO.podeTransicionarPara(StatusOS.FINALIZADA)).isFalse();
        assertThat(StatusOS.EM_EXECUCAO.podeTransicionarPara(StatusOS.AGUARDANDO_APROVACAO)).isFalse();
    }

    @Test
    void statusEntregaPermiteLiberarBloquearDeNovoEEntregar() {
        assertThat(StatusEntrega.NAO_LIBERADA.podeTransicionarPara(StatusEntrega.LIBERADA_PARA_ENTREGA)).isTrue();
        assertThat(StatusEntrega.LIBERADA_PARA_ENTREGA.podeTransicionarPara(StatusEntrega.NAO_LIBERADA)).isTrue();
        assertThat(StatusEntrega.LIBERADA_PARA_ENTREGA.podeTransicionarPara(StatusEntrega.ENTREGUE)).isTrue();
        assertThat(StatusEntrega.ENTREGUE.podeTransicionarPara(StatusEntrega.NAO_LIBERADA)).isFalse();
    }
}

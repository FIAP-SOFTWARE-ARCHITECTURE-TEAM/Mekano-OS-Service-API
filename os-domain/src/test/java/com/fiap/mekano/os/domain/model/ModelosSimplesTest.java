package com.fiap.mekano.os.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class ModelosSimplesTest {

    @Test
    void tipoOrcamentoAssumeInicialQuandoAusenteEInterpretaMaiusculasEMinusculas() {
        assertThat(TipoOrcamento.de(null)).isEqualTo(TipoOrcamento.INICIAL);
        assertThat(TipoOrcamento.de(" ")).isEqualTo(TipoOrcamento.INICIAL);
        assertThat(TipoOrcamento.de("adendo")).isEqualTo(TipoOrcamento.ADENDO);
        assertThat(TipoOrcamento.de(" INICIAL ")).isEqualTo(TipoOrcamento.INICIAL);
        assertThatThrownBy(() -> TipoOrcamento.de("outro")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void atorSistemaTemUsuarioEPerfilSistema() {
        assertThat(Ator.SISTEMA.usuarioId()).isEqualTo("SISTEMA");
        assertThat(Ator.SISTEMA.perfil()).isEqualTo("SISTEMA");
        assertThatThrownBy(() -> new Ator(null, "X")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Ator("x", null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void historicoTruncaObservacaoLongaEExigeCamposObrigatorios() {
        UUID os = UUID.randomUUID();
        var agora = LocalDateTime.now();
        var h = new StatusHistorico(os, null, StatusOS.RECEBIDA, "u", "RECEPCIONISTA", agora, null, "x".repeat(400));

        assertThat(h.observacao()).hasSize(255);
        assertThat(new StatusHistorico(os, null, StatusOS.RECEBIDA, "u", "P", agora, null, null).observacao()).isNull();
        assertThatThrownBy(() -> new StatusHistorico(null, null, StatusOS.RECEBIDA, "u", "P", agora, null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new StatusHistorico(os, null, null, "u", "P", agora, null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new StatusHistorico(os, null, StatusOS.RECEBIDA, null, "P", agora, null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new StatusHistorico(os, null, StatusOS.RECEBIDA, "u", null, agora, null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new StatusHistorico(os, null, StatusOS.RECEBIDA, "u", "P", null, null, null))
                .isInstanceOf(NullPointerException.class);
    }
}

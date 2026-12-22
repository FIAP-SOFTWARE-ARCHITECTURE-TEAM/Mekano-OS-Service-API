package com.fiap.mekano.os.infrastructure.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fiap.mekano.os.domain.model.StatusHistorico;
import com.fiap.mekano.os.domain.model.StatusOS;

import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;

@QuarkusTest
class StatusHistoricoRepositoryImplTest {

    @Inject
    StatusHistoricoRepositoryImpl repository;

    private StatusHistorico linha(UUID os, StatusOS de, StatusOS para, LocalDateTime em, UUID eventId) {
        return new StatusHistorico(os, de, para, "u-1", "RECEPCIONISTA", em, eventId, "obs");
    }

    @Test
    @TestTransaction
    void gravaEListaEmOrdemCronologica() {
        UUID os = UUID.randomUUID();
        LocalDateTime t0 = LocalDateTime.of(2026, 12, 21, 10, 0);
        UUID eventId = UUID.randomUUID();
        repository.registrar(linha(os, StatusOS.RECEBIDA, StatusOS.EM_DIAGNOSTICO, t0.plusMinutes(5), null));
        repository.registrar(linha(os, null, StatusOS.RECEBIDA, t0, null));
        repository.registrar(linha(os, StatusOS.EM_DIAGNOSTICO, StatusOS.AGUARDANDO_APROVACAO, t0.plusMinutes(9), eventId));
        repository.registrar(linha(UUID.randomUUID(), null, StatusOS.RECEBIDA, t0, null));

        var historico = repository.listarPorOs(os);

        assertThat(historico).extracting(StatusHistorico::statusNovo)
                .containsExactly(StatusOS.RECEBIDA, StatusOS.EM_DIAGNOSTICO, StatusOS.AGUARDANDO_APROVACAO);
        assertThat(historico.get(0).statusAnterior()).isNull();
        assertThat(historico.get(2).eventId()).isEqualTo(eventId);
        assertThat(historico.get(2).perfil()).isEqualTo("RECEPCIONISTA");
    }

    @Test
    @TestTransaction
    void ultimoStatusAnteriorDevolveOOrigemDaUltimaChegadaAoStatus() {
        UUID os = UUID.randomUUID();
        LocalDateTime t0 = LocalDateTime.of(2026, 12, 21, 10, 0);
        repository.registrar(linha(os, StatusOS.EM_EXECUCAO, StatusOS.FINALIZADA, t0, null));
        repository.registrar(linha(os, StatusOS.FINALIZADA, StatusOS.EM_EXECUCAO, t0.plusMinutes(1), null));
        repository.registrar(linha(os, StatusOS.AGUARDANDO_EXECUCAO, StatusOS.FINALIZADA, t0.plusMinutes(2), null));

        assertThat(repository.ultimoStatusAnterior(os, StatusOS.FINALIZADA)).contains(StatusOS.AGUARDANDO_EXECUCAO);
        assertThat(repository.ultimoStatusAnterior(os, StatusOS.CANCELADA)).isEmpty();
        assertThat(repository.ultimoStatusAnterior(UUID.randomUUID(), StatusOS.FINALIZADA)).isEmpty();
    }
}

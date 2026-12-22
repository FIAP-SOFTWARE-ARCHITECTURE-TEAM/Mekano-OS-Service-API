package com.fiap.mekano.os.domain.port.out;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.fiap.mekano.os.domain.model.StatusHistorico;
import com.fiap.mekano.os.domain.model.StatusOS;

/** Histórico de status da OS (RN-006): somente inserção, na mesma transação da mudança. */
public interface StatusHistoricoPort {

    void registrar(StatusHistorico historico);

    /** Histórico da OS, do mais antigo ao mais recente. */
    List<StatusHistorico> listarPorOs(UUID osUuid);

    /** Status anterior da última mudança que levou a OS a {@code statusNovo} (compensação da RN-014). */
    Optional<StatusOS> ultimoStatusAnterior(UUID osUuid, StatusOS statusNovo);
}

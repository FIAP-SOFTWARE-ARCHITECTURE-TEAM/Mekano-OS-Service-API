package com.fiap.mekano.os.domain.port.out;

import java.util.Optional;
import java.util.UUID;

/** Consulta somente-leitura de veículos no Registry. */
public interface VeiculoQueryPort {

    /** Dados do veículo no Registry; inativo conta como inexistente para a OS (RN-033). */
    record VeiculoSnapshot(UUID uuid, UUID clienteUuid, boolean ativo) {
    }

    /** Veículo ativo, ou vazio se inexistente ou inativo (a OS trata inativo como inexistente, RN-033). */
    Optional<VeiculoSnapshot> buscarAtivo(UUID veiculoUuid);
}

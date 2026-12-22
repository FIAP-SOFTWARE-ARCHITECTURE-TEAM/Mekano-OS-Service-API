package com.fiap.mekano.os.infrastructure.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.fiap.mekano.os.domain.model.StatusHistorico;
import com.fiap.mekano.os.domain.model.StatusOS;
import com.fiap.mekano.os.domain.port.out.StatusHistoricoPort;
import com.fiap.mekano.os.infrastructure.entity.OsStatusHistoricoEntity;

import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

/** Persistência do histórico de status (somente inserção, RN-006). */
@ApplicationScoped
public class StatusHistoricoRepositoryImpl implements StatusHistoricoPort {

    private final OsStatusHistoricoPanacheRepository panacheRepository;

    public StatusHistoricoRepositoryImpl(OsStatusHistoricoPanacheRepository panacheRepository) {
        this.panacheRepository = panacheRepository;
    }

    @Override
    public void registrar(StatusHistorico historico) {
        OsStatusHistoricoEntity entity = new OsStatusHistoricoEntity();
        entity.setOsUuid(historico.osUuid());
        entity.setStatusAnterior(historico.statusAnterior() == null ? null : historico.statusAnterior().name());
        entity.setStatusNovo(historico.statusNovo().name());
        entity.setUsuarioId(historico.usuarioId());
        entity.setPerfil(historico.perfil());
        entity.setOcorridoEm(historico.ocorridoEm());
        entity.setEventId(historico.eventId());
        entity.setObservacao(historico.observacao());
        panacheRepository.persist(entity);
    }

    @Override
    public List<StatusHistorico> listarPorOs(UUID osUuid) {
        return panacheRepository.find("osUuid = ?1", Sort.by("ocorridoEm").and("id"), osUuid)
                .list().stream().map(this::toDomain).toList();
    }

    @Override
    public Optional<StatusOS> ultimoStatusAnterior(UUID osUuid, StatusOS statusNovo) {
        return panacheRepository
                .find("osUuid = ?1 AND statusNovo = ?2 AND statusAnterior IS NOT NULL",
                        Sort.by("ocorridoEm", Sort.Direction.Descending).and("id", Sort.Direction.Descending),
                        osUuid, statusNovo.name())
                .page(Page.ofSize(1))
                .firstResultOptional()
                .map(e -> StatusOS.valueOf(e.getStatusAnterior()));
    }

    private StatusHistorico toDomain(OsStatusHistoricoEntity e) {
        return new StatusHistorico(
                e.getOsUuid(),
                e.getStatusAnterior() == null ? null : StatusOS.valueOf(e.getStatusAnterior()),
                StatusOS.valueOf(e.getStatusNovo()),
                e.getUsuarioId(), e.getPerfil(), e.getOcorridoEm(), e.getEventId(), e.getObservacao());
    }
}

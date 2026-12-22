package com.fiap.mekano.os.infrastructure.repository;

import com.fiap.mekano.os.infrastructure.entity.OsStatusHistoricoEntity;

import io.quarkus.hibernate.orm.panache.PanacheRepository;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class OsStatusHistoricoPanacheRepository implements PanacheRepository<OsStatusHistoricoEntity> {
}

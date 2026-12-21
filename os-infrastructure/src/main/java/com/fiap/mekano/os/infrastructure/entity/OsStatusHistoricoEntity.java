package com.fiap.mekano.os.infrastructure.entity;

import java.time.LocalDateTime;
import java.util.UUID;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Histórico imutável de status da OS (RN-006): sem colunas de auditoria nem atualização. */
@Entity
@Table(name = "os_status_historico")
@Getter
@Setter
@NoArgsConstructor
public class OsStatusHistoricoEntity extends PanacheEntityBase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "os_uuid", nullable = false, updatable = false)
    private UUID osUuid;

    @Column(name = "status_anterior", length = 30, updatable = false)
    private String statusAnterior;

    @Column(name = "status_novo", nullable = false, length = 30, updatable = false)
    private String statusNovo;

    @Column(name = "usuario_id", nullable = false, length = 100, updatable = false)
    private String usuarioId;

    @Column(nullable = false, length = 30, updatable = false)
    private String perfil;

    @Column(name = "ocorrido_em", nullable = false, updatable = false)
    private LocalDateTime ocorridoEm;

    @Column(name = "event_id", updatable = false)
    private UUID eventId;

    @Column(length = 255, updatable = false)
    private String observacao;
}

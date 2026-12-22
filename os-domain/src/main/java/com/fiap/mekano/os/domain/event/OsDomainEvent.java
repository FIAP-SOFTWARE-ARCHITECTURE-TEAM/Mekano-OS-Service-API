package com.fiap.mekano.os.domain.event;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Contrato base para eventos de domínio publicados pela OS (Outbox + SNS).
 *
 * <p>Todo evento carrega {@code eventId} (idempotência e {@code MessageDeduplicationId}),
 * {@code osUuid} (agregado e {@code MessageGroupId}) e {@code occurredAt} em UTC, serializado como
 * {@code YYYY-MM-DDTHH:mm:ssZ} (API_CONTRACTS §6.1).
 */
public interface OsDomainEvent {

    /** Formato de timestamp dos eventos: {@code YYYY-MM-DDTHH:mm:ssZ} (UTC). */
    DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'");

    UUID eventId();

    UUID osUuid();

    String eventType();

    /** Instante do evento em UTC (sem fração de segundo). */
    LocalDateTime occurredAt();

    /** Relógio dos eventos: agora em UTC, truncado em segundos. */
    static LocalDateTime agoraUtc() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);
    }

    /** Formata um instante UTC no padrão {@code YYYY-MM-DDTHH:mm:ssZ}. */
    static String formatar(LocalDateTime utc) {
        return utc.truncatedTo(ChronoUnit.SECONDS).format(TIMESTAMP_FORMAT);
    }
}

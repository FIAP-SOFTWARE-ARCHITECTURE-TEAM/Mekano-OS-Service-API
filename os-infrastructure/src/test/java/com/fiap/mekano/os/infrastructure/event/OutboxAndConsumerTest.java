package com.fiap.mekano.os.infrastructure.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fiap.mekano.os.domain.event.DiagnosticoFinalizadoEvent;
import com.fiap.mekano.os.domain.event.OSCanceladaEvent;
import com.fiap.mekano.os.domain.event.OSEntregueEvent;
import com.fiap.mekano.os.domain.event.OSExecucaoIniciadaEvent;
import com.fiap.mekano.os.domain.event.OSFinalizadaEvent;
import com.fiap.mekano.os.domain.event.OrdemDeServicoCriadaEvent;
import com.fiap.mekano.os.domain.event.OsDomainEvent;
import com.fiap.mekano.os.domain.event.OsTransitionedEvent;
import com.fiap.mekano.os.domain.model.ItemOs;
import com.fiap.mekano.os.domain.model.StatusOS;
import com.fiap.mekano.os.domain.model.TipoItemOs;
import com.fiap.mekano.os.domain.port.in.OrdemDeServicoServicePort;
import com.fiap.mekano.os.domain.port.out.ProcessedEventsPort;
import com.fiap.mekano.os.infrastructure.entity.OutboxEventEntity;

import jakarta.enterprise.inject.Instance;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.PublishRequest;
import software.amazon.awssdk.services.sns.model.PublishResponse;
import software.amazon.awssdk.services.sqs.SqsClient;

@ExtendWith(MockitoExtension.class)
class OutboxAndConsumerTest {

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Mock
    OutboxEventPanacheRepository outboxRepository;
    @Mock
    SnsClient snsClient;
    @Mock
    SqsClient sqsClient;
    @Mock
    ProcessedEventsPort processedEvents;
    @Mock
    Instance<OrdemDeServicoServicePort> osServiceInstance;
    @Mock
    OrdemDeServicoServicePort osService;

    @Test
    void outboxPublisherPersisteEventoPendente() {
        var publisher = new OutboxEventPublisher(outboxRepository, objectMapper);
        var event = OSFinalizadaEvent.of(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), java.math.BigDecimal.TEN);

        publisher.publish(event);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepository).persist(captor.capture());
        OutboxEventEntity saved = captor.getValue();
        assertThat(saved.getEventId()).isEqualTo(event.eventId());
        assertThat(saved.getAggregateId()).isEqualTo(event.osUuid());
        assertThat(saved.getEventType()).isEqualTo("OSFinalizada");
        assertThat(saved.getStatus()).isEqualTo("PENDING");
        assertThat(saved.getPayload()).contains("OSFinalizada", "\"version\":\"1.0\"", event.osUuid().toString());
    }

    @Test
    void eventosPublicadosAtendemAosSchemasDocumentados() throws Exception {
        var publisher = new OutboxEventPublisher(outboxRepository, objectMapper);
        UUID osId = UUID.randomUUID();
        UUID cliId = UUID.randomUUID();
        UUID veiId = UUID.randomUUID();
        UUID orcId = UUID.randomUUID();
        UUID mecId = UUID.randomUUID();
        ItemOs item = ItemOs.create(UUID.randomUUID(), TipoItemOs.PECA, "Filtro", BigDecimal.TEN, 1L);

        List<OsDomainEvent> eventos = List.of(
                OrdemDeServicoCriadaEvent.of(osId, cliId, veiId, "Freio"),
                DiagnosticoFinalizadoEvent.of(osId, cliId, "Troca", List.of(item), BigDecimal.TEN),
                OSExecucaoIniciadaEvent.of(osId, mecId, "Iniciando"),
                OSFinalizadaEvent.of(osId, cliId, orcId, BigDecimal.TEN),
                OSCanceladaEvent.of(osId, orcId, "Desistência"),
                OSEntregueEvent.of(osId, "João"),
                OsTransitionedEvent.of(osId, StatusOS.RECEBIDA, StatusOS.EM_DIAGNOSTICO, "Início"));

        for (OsDomainEvent ev : eventos) {
            publisher.publish(ev);
        }

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepository, org.mockito.Mockito.times(eventos.size())).persist(captor.capture());

        Path schemasDir = Path.of("../docs/events/schemas");
        for (OutboxEventEntity entity : captor.getAllValues()) {
            Path schemaFile = schemasDir.resolve(entity.getEventType() + ".json");
            assertThat(Files.exists(schemaFile)).as("Schema existe para %s", entity.getEventType()).isTrue();

            JsonNode schema = objectMapper.readTree(Files.readString(schemaFile));
            JsonNode payload = objectMapper.readTree(entity.getPayload());

            assertThat(payload.get("eventType").asText()).isEqualTo(entity.getEventType());
            assertThat(payload.get("version").asText()).isEqualTo("1.0");
            for (JsonNode req : schema.get("required")) {
                String field = req.asText();
                assertThat(payload.hasNonNull(field))
                        .as("Campo obrigatório %s em %s", field, entity.getEventType())
                        .isTrue();
            }
        }
    }

    @Test
    void relayPublicaNoSnsFifoEMarcaPublishedOuFailed() {
        var relay = new OutboxRelayJob(
                outboxRepository, snsClient, Optional.of("arn:aws:sns:us-east-1:000000000000:os-events.fifo"), true);

        OutboxEventEntity entity = new OutboxEventEntity();
        entity.setEventId(UUID.randomUUID());
        entity.setAggregateId(UUID.randomUUID());
        entity.setEventType("OSFinalizada");
        entity.setPayload("{}");

        when(snsClient.publish(any(PublishRequest.class))).thenReturn(PublishResponse.builder().messageId("m1").build());
        relay.publishSingle(entity);

        assertThat(entity.getStatus()).isEqualTo("PUBLISHED");
        assertThat(entity.getPublishedAt()).isNotNull();

        OutboxEventEntity falha = new OutboxEventEntity();
        falha.setEventId(UUID.randomUUID());
        falha.setAggregateId(UUID.randomUUID());
        falha.setEventType("OSFinalizada");
        falha.setPayload("{}");
        falha.setAttempts(9);
        doThrow(new RuntimeException("SNS down")).when(snsClient).publish(any(PublishRequest.class));

        relay.publishSingle(falha);
        assertThat(falha.getStatus()).isEqualTo("FAILED");
        assertThat(falha.getAttempts()).isEqualTo(10);
        assertThat(falha.getLastError()).isEqualTo("SNS down");
    }

    @Test
    void consumerProcessaEventosComIdempotenciaEEnvelopeSns() {
        var consumer = new OsInboundSqsConsumer(
                sqsClient, objectMapper, processedEvents, osServiceInstance, Optional.empty(), false);
        when(osServiceInstance.get()).thenReturn(osService);

        UUID eventId = UUID.randomUUID();
        UUID osUuid = UUID.randomUUID();
        UUID orcUuid = UUID.randomUUID();

        // Envelope SNS (campo Message)
        String snsEnvelope = """
                {"Message":"{\\"eventId\\":\\"%s\\",\\"eventType\\":\\"OrcamentoAprovado\\",\\"osUuid\\":\\"%s\\",\\"orcamentoUuid\\":\\"%s\\"}"}
                """.formatted(eventId, osUuid, orcUuid);

        when(processedEvents.alreadyProcessed(eventId)).thenReturn(false);
        consumer.processarMensagem(snsEnvelope);
        verify(osService).registrarAprovacaoOrcamento(osUuid, orcUuid);
        verify(processedEvents).markProcessed(eventId, "OrcamentoAprovado");

        // Reentrega duplicada -> ignorada
        when(processedEvents.alreadyProcessed(eventId)).thenReturn(true);
        consumer.processarMensagem(snsEnvelope);
        verify(osService, org.mockito.Mockito.times(1)).registrarAprovacaoOrcamento(osUuid, orcUuid);

        // PagamentoConfirmado direto (sem envelope SNS)
        UUID pagEventId = UUID.randomUUID();
        when(processedEvents.alreadyProcessed(pagEventId)).thenReturn(false);
        consumer.processarMensagem("""
                {"eventId":"%s","eventType":"PagamentoConfirmado","osUuid":"%s"}
                """.formatted(pagEventId, osUuid));
        verify(osService).liberarEntregaPorPagamento(osUuid);

        // OrcamentoReprovado
        UUID repEventId = UUID.randomUUID();
        when(processedEvents.alreadyProcessed(repEventId)).thenReturn(false);
        consumer.processarMensagem("""
                {"eventId":"%s","eventType":"OrcamentoReprovado","osUuid":"%s","motivo":"Caro"}
                """.formatted(repEventId, osUuid));
        verify(osService).cancelarPorOrcamento(osUuid, "Caro");
    }

    @Test
    void consumerRejeitaPayloadInvalido() {
        var consumer = new OsInboundSqsConsumer(
                sqsClient, objectMapper, processedEvents, osServiceInstance, Optional.empty(), false);

        assertThatThrownBy(() -> consumer.processarMensagem("{invalido"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> consumer.processarMensagem("{}"))
                .isInstanceOf(IllegalArgumentException.class);
        verify(processedEvents, never()).markProcessed(any(), any());
    }
}

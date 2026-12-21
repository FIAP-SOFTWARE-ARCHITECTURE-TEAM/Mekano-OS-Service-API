package com.fiap.mekano.os.infrastructure.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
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
import com.fiap.mekano.os.domain.event.RefazerOrcamentoSolicitadoEvent;
import com.fiap.mekano.os.domain.event.ReservaPecasSolicitadaEvent;
import com.fiap.mekano.os.domain.model.Ator;
import com.fiap.mekano.os.domain.model.ItemOs;
import com.fiap.mekano.os.domain.model.StatusOS;
import com.fiap.mekano.os.domain.model.TipoItemOs;
import com.fiap.mekano.os.domain.model.TipoOrcamento;
import com.fiap.mekano.os.domain.port.in.DecisaoOrcamentoCommand;
import com.fiap.mekano.os.domain.port.in.EventoOsCommand;
import com.fiap.mekano.os.domain.port.in.ExecucaoFinalizadaCommand;
import com.fiap.mekano.os.domain.port.in.OrcamentoGeradoCommand;
import com.fiap.mekano.os.domain.port.in.OrdemDeServicoServicePort;
import com.fiap.mekano.os.domain.port.in.PagamentoConfirmadoCommand;
import com.fiap.mekano.os.domain.port.in.ReservaPecasRecusadaCommand;
import com.fiap.mekano.os.domain.port.out.ProcessedEventsPort;
import com.fiap.mekano.os.infrastructure.entity.OutboxEventEntity;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.enterprise.inject.Instance;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.PublishRequest;
import software.amazon.awssdk.services.sns.model.PublishResponse;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

@ExtendWith(MockitoExtension.class)
class OutboxAndConsumerTest {

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private EventosMetricas metricas;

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

    private final UUID osUuid = UUID.randomUUID();
    private final UUID orcUuid = UUID.randomUUID();

    @BeforeEach
    void setup() {
        metricas = new EventosMetricas(registry);
    }

    private OsInboundSqsConsumer consumer(boolean habilitado) {
        return new OsInboundSqsConsumer(sqsClient, objectMapper, processedEvents, osServiceInstance, metricas,
                Optional.of("http://sqs/os-inbound.fifo"), Optional.of("http://sqs/os-inbound-dlq.fifo"),
                habilitado, 5);
    }

    // ───────────── Outbox ─────────────

    @Test
    void outboxPublisherPersisteEventoPendenteComTimestampUtcComZ() throws Exception {
        var publisher = new OutboxEventPublisher(outboxRepository, objectMapper);
        var event = OSFinalizadaEvent.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), BigDecimal.TEN);

        publisher.publish(event);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepository).persist(captor.capture());
        OutboxEventEntity saved = captor.getValue();
        assertThat(saved.getEventId()).isEqualTo(event.eventId());
        assertThat(saved.getAggregateId()).isEqualTo(event.osUuid());
        assertThat(saved.getEventType()).isEqualTo("OSFinalizada");
        assertThat(saved.getStatus()).isEqualTo("PENDING");
        assertThat(saved.getPayload()).contains("OSFinalizada", "\"version\":\"1.0\"", event.osUuid().toString());
        assertThat(objectMapper.readTree(saved.getPayload()).get("occurredAt").asText())
                .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z");
    }

    @Test
    void eventosPublicadosAtendemAosSchemasDocumentados() throws Exception {
        var publisher = new OutboxEventPublisher(outboxRepository, objectMapper);
        UUID cliId = UUID.randomUUID();
        ItemOs item = ItemOs.create(UUID.randomUUID(), TipoItemOs.PECA, "Filtro", BigDecimal.TEN, 1L);

        List<OsDomainEvent> eventos = List.of(
                OrdemDeServicoCriadaEvent.of(osUuid, cliId, UUID.randomUUID(), "Freio"),
                DiagnosticoFinalizadoEvent.of(osUuid, cliId, "Troca", List.of(item), BigDecimal.TEN),
                OSExecucaoIniciadaEvent.of(osUuid, UUID.randomUUID(), "Iniciando"),
                OSFinalizadaEvent.of(osUuid, cliId, orcUuid, BigDecimal.TEN),
                OSCanceladaEvent.of(osUuid, orcUuid, "Desistência"),
                OSEntregueEvent.of(osUuid, "João"),
                OsTransitionedEvent.of(osUuid, StatusOS.RECEBIDA, StatusOS.EM_DIAGNOSTICO, "Início",
                        new Ator("u-1", "RECEPCIONISTA")),
                ReservaPecasSolicitadaEvent.of(osUuid, orcUuid, TipoOrcamento.INICIAL,
                        List.of(new ReservaPecasSolicitadaEvent.PecaReserva(UUID.randomUUID(), 2))),
                RefazerOrcamentoSolicitadoEvent.of(osUuid, orcUuid, TipoOrcamento.ADENDO,
                        List.of(new RefazerOrcamentoSolicitadoEvent.ItemRecusado(UUID.randomUUID(), "inativa"))));

        for (OsDomainEvent ev : eventos) {
            publisher.publish(ev);
        }

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepository, times(eventos.size())).persist(captor.capture());

        Path schemasDir = Path.of("../docs/events/schemas");
        for (OutboxEventEntity entity : captor.getAllValues()) {
            Path schemaFile = schemasDir.resolve(entity.getEventType() + ".json");
            assertThat(Files.exists(schemaFile)).as("Schema existe para %s", entity.getEventType()).isTrue();

            JsonNode schema = objectMapper.readTree(Files.readString(schemaFile));
            JsonNode payload = objectMapper.readTree(entity.getPayload());

            assertThat(payload.get("eventType").asText()).isEqualTo(entity.getEventType());
            assertThat(payload.get("version").asText()).isEqualTo("1.0");
            assertThat(payload.get("occurredAt").asText()).endsWith("Z");
            for (JsonNode req : schema.get("required")) {
                String field = req.asText();
                assertThat(payload.hasNonNull(field))
                        .as("Campo obrigatório %s em %s", field, entity.getEventType())
                        .isTrue();
            }
        }
    }

    // ───────────── Relay ─────────────

    private OutboxEventEntity outbox() {
        OutboxEventEntity entity = new OutboxEventEntity();
        entity.setEventId(UUID.randomUUID());
        entity.setAggregateId(UUID.randomUUID());
        entity.setEventType("OSFinalizada");
        entity.setPayload("{}");
        return entity;
    }

    @Test
    void relayPublicaNoSnsFifoComGrupoEDeduplicacaoEMarcaPublishedOuFailed() {
        var relay = new OutboxRelayJob(outboxRepository, metricas, snsClient,
                Optional.of("arn:aws:sns:us-east-1:000000000000:os-events.fifo"), true);

        OutboxEventEntity entity = outbox();
        when(snsClient.publish(any(PublishRequest.class))).thenReturn(PublishResponse.builder().messageId("m1").build());
        relay.publishSingle(entity);

        assertThat(entity.getStatus()).isEqualTo("PUBLISHED");
        assertThat(entity.getPublishedAt()).isNotNull();
        ArgumentCaptor<PublishRequest> captor = ArgumentCaptor.forClass(PublishRequest.class);
        verify(snsClient).publish(captor.capture());
        assertThat(captor.getValue().messageGroupId()).isEqualTo(entity.getAggregateId().toString());
        assertThat(captor.getValue().messageDeduplicationId()).isEqualTo(entity.getEventId().toString());

        OutboxEventEntity falha = outbox();
        falha.setAttempts(9);
        doThrow(new RuntimeException("SNS down")).when(snsClient).publish(any(PublishRequest.class));

        relay.publishSingle(falha);
        assertThat(falha.getStatus()).isEqualTo("FAILED");
        assertThat(falha.getAttempts()).isEqualTo(10);
        assertThat(falha.getLastError()).isEqualTo("SNS down");
        assertThat(registry.get(EventosMetricas.FALHA_DEFINITIVA).tag("origem", "outbox").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void falhaAindaComTentativasRestantesNaoGeraMetricaDefinitiva() {
        var relay = new OutboxRelayJob(outboxRepository, metricas, snsClient, Optional.of("arn"), true);
        OutboxEventEntity entity = outbox();
        doThrow(new RuntimeException("SNS down")).when(snsClient).publish(any(PublishRequest.class));

        relay.publishSingle(entity);

        assertThat(entity.getStatus()).isEqualTo("PENDING");
        assertThat(entity.getAttempts()).isEqualTo(1);
        assertThat(registry.find(EventosMetricas.FALHA_DEFINITIVA).counter()).isNull();
    }

    @Test
    void relayDesabilitadoOuSemTopicoNaoConsultaAOutbox() {
        new OutboxRelayJob(outboxRepository, metricas, snsClient, Optional.of("arn"), false).processPending();
        new OutboxRelayJob(outboxRepository, metricas, snsClient, Optional.empty(), true).processPending();

        org.mockito.Mockito.verifyNoInteractions(outboxRepository, snsClient);
    }

    // ───────────── Consumidor ─────────────

    private String corpo(String tipo, UUID eventId, String extras) {
        return "{\"eventId\":\"%s\",\"eventType\":\"%s\",\"osUuid\":\"%s\"%s}"
                .formatted(eventId, tipo, osUuid, extras.isEmpty() ? "" : "," + extras);
    }

    @Test
    void consumerProcessaEventoDeOrcamentoComIdempotenciaEEnvelopeSns() throws Exception {
        var consumer = consumer(false);
        when(osServiceInstance.get()).thenReturn(osService);
        UUID eventId = UUID.randomUUID();
        String interno = corpo("OrcamentoAprovado", eventId, "\"orcamentoUuid\":\"" + orcUuid + "\"");
        String envelope = objectMapper.writeValueAsString(Map.of("Type", "Notification", "Message", interno));

        when(processedEvents.alreadyProcessed(eventId)).thenReturn(false);
        consumer.processarMensagem(envelope);

        ArgumentCaptor<DecisaoOrcamentoCommand> captor = ArgumentCaptor.forClass(DecisaoOrcamentoCommand.class);
        verify(osService).registrarOrcamentoAprovado(captor.capture());
        assertThat(captor.getValue().osUuid()).isEqualTo(osUuid);
        assertThat(captor.getValue().orcamentoUuid()).isEqualTo(orcUuid);
        assertThat(captor.getValue().tipo()).isEqualTo(TipoOrcamento.INICIAL);
        verify(processedEvents).markProcessed(eventId, "OrcamentoAprovado");

        when(processedEvents.alreadyProcessed(eventId)).thenReturn(true);
        consumer.processarMensagem(envelope);
        verify(osService, times(1)).registrarOrcamentoAprovado(any());
    }

    @Test
    void consumerRoteiaCadaTipoDeEventoParaOCasoDeUsoCerto() {
        var consumer = consumer(false);
        when(osServiceInstance.get()).thenReturn(osService);
        UUID item = UUID.randomUUID();

        consumer.processarMensagem(corpo("OrcamentoGerado", UUID.randomUUID(),
                "\"orcamentoUuid\":\"" + orcUuid + "\",\"tipo\":\"ADENDO\",\"substituiOrcamentoUuid\":\""
                        + UUID.randomUUID() + "\",\"itens\":[{\"referenciaUuid\":\"" + item
                        + "\",\"tipo\":\"PECA\",\"descricao\":\"Disco\",\"valorUnitario\":50.5,\"quantidade\":2}]"));
        ArgumentCaptor<OrcamentoGeradoCommand> gerado = ArgumentCaptor.forClass(OrcamentoGeradoCommand.class);
        verify(osService).registrarOrcamentoGerado(gerado.capture());
        assertThat(gerado.getValue().tipo()).isEqualTo(TipoOrcamento.ADENDO);
        assertThat(gerado.getValue().itens()).hasSize(1);
        assertThat(gerado.getValue().itens().get(0).valorUnitario()).isEqualByComparingTo("50.5");
        assertThat(gerado.getValue().itens().get(0).quantidade()).isEqualTo(2L);

        consumer.processarMensagem(corpo("OrcamentoReprovado", UUID.randomUUID(), "\"motivo\":\"Caro\""));
        ArgumentCaptor<DecisaoOrcamentoCommand> reprovado = ArgumentCaptor.forClass(DecisaoOrcamentoCommand.class);
        verify(osService).registrarOrcamentoReprovado(reprovado.capture());
        assertThat(reprovado.getValue().motivo()).isEqualTo("Caro");

        consumer.processarMensagem(corpo("OrcamentoExpirado", UUID.randomUUID(), ""));
        verify(osService).registrarOrcamentoExpirado(any());

        consumer.processarMensagem(corpo("PagamentoConfirmado", UUID.randomUUID(), "\"entregaLiberada\":false"));
        consumer.processarMensagem(corpo("PagamentoConfirmado", UUID.randomUUID(), ""));
        ArgumentCaptor<PagamentoConfirmadoCommand> pagamento = ArgumentCaptor.forClass(PagamentoConfirmadoCommand.class);
        verify(osService, times(2)).aplicarPagamentoConfirmado(pagamento.capture());
        assertThat(pagamento.getAllValues()).extracting(PagamentoConfirmadoCommand::entregaLiberada)
                .containsExactly(false, true);

        consumer.processarMensagem(corpo("PagamentoEstornado", UUID.randomUUID(), ""));
        verify(osService).aplicarPagamentoEstornado(any(EventoOsCommand.class));
        consumer.processarMensagem(corpo("CobrancaFalhou", UUID.randomUUID(), ""));
        verify(osService).compensarCobrancaFalhou(any(EventoOsCommand.class));

        consumer.processarMensagem(corpo("ExecucaoFinalizada", UUID.randomUUID(),
                "\"finalizadaEm\":\"2026-12-21T10:15:30\",\"observacao\":\"ok\""));
        consumer.processarMensagem(corpo("ExecucaoFinalizada", UUID.randomUUID(),
                "\"finalizadaEm\":\"2026-12-21T10:15:30Z\""));
        ArgumentCaptor<ExecucaoFinalizadaCommand> exec = ArgumentCaptor.forClass(ExecucaoFinalizadaCommand.class);
        verify(osService, times(2)).finalizarPorExecucao(exec.capture());
        assertThat(exec.getAllValues().get(0).finalizadaEm()).isEqualTo("2026-12-21T10:15:30");
        assertThat(exec.getAllValues().get(1).finalizadaEm()).isEqualTo("2026-12-21T10:15:30");
        assertThat(exec.getAllValues().get(0).observacao()).isEqualTo("ok");

        consumer.processarMensagem(corpo("ReservaPecasRecusada", UUID.randomUUID(),
                "\"orcamentoUuid\":\"" + orcUuid + "\",\"itens\":[{\"pecaUuid\":\"" + item + "\",\"motivo\":\"inativa\"}]"));
        ArgumentCaptor<ReservaPecasRecusadaCommand> recusada = ArgumentCaptor.forClass(ReservaPecasRecusadaCommand.class);
        verify(osService).compensarReservaRecusada(recusada.capture());
        assertThat(recusada.getValue().itens()).hasSize(1);
        verify(processedEvents, times(10)).markProcessed(any(), any());
    }

    @Test
    void tipoDesconhecidoEIgnoradoSemMarcarComoProcessado() {
        var consumer = consumer(false);
        when(osServiceInstance.get()).thenReturn(osService);

        consumer.processarMensagem(corpo("OutroEvento", UUID.randomUUID(), ""));

        verify(processedEvents, never()).markProcessed(any(), any());
        org.mockito.Mockito.verifyNoInteractions(osService);
    }

    @Test
    void payloadInvalidoLancaMensagemInvalida() {
        var consumer = consumer(false);

        assertThatThrownBy(() -> consumer.processarMensagem("{invalido")).isInstanceOf(MensagemInvalidaException.class);
        assertThatThrownBy(() -> consumer.processarMensagem("[]")).isInstanceOf(MensagemInvalidaException.class);
        assertThatThrownBy(() -> consumer.processarMensagem("{}")).isInstanceOf(MensagemInvalidaException.class);
        assertThatThrownBy(() -> consumer.processarMensagem("{\"eventId\":\"x\",\"osUuid\":\"" + osUuid + "\"}"))
                .isInstanceOf(MensagemInvalidaException.class);
        assertThatThrownBy(() -> consumer.processarMensagem(
                "{\"eventId\":\"" + UUID.randomUUID() + "\",\"osUuid\":\"" + osUuid + "\"}"))
                .isInstanceOf(MensagemInvalidaException.class);
        assertThatThrownBy(() -> consumer.processarMensagem("{\"Message\":\"nao-json\"}"))
                .isInstanceOf(MensagemInvalidaException.class);
        assertThatThrownBy(() -> consumer.processarMensagem(
                corpo("OrcamentoAprovado", UUID.randomUUID(), "\"tipo\":\"OUTRO\"")))
                .isInstanceOf(MensagemInvalidaException.class);
        verify(processedEvents, never()).markProcessed(any(), any());
    }

    @Test
    void itemDeOrcamentoMalformadoEhMensagemInvalida() {
        var consumer = consumer(false);
        when(osServiceInstance.get()).thenReturn(osService);

        assertThatThrownBy(() -> consumer.processarMensagem(corpo("OrcamentoGerado", UUID.randomUUID(),
                "\"tipo\":\"ADENDO\",\"itens\":[{\"referenciaUuid\":\"" + UUID.randomUUID() + "\",\"tipo\":\"NADA\"}]"))).isInstanceOf(MensagemInvalidaException.class);
        assertThatThrownBy(() -> consumer.processarMensagem(corpo("OrcamentoGerado", UUID.randomUUID(),
                "\"tipo\":\"ADENDO\",\"itens\":[{\"referenciaUuid\":\"zzz\",\"tipo\":\"PECA\"}]")))
                .isInstanceOf(MensagemInvalidaException.class);
        assertThatThrownBy(() -> consumer.processarMensagem(corpo("ExecucaoFinalizada", UUID.randomUUID(),
                "\"finalizadaEm\":\"ontem\""))).isInstanceOf(MensagemInvalidaException.class);
    }

    @Test
    void itemDeAdendoIncompletoVaiDiretoADlqSemReentrega() {
        String referencia = "\"referenciaUuid\":\"" + UUID.randomUUID() + "\"";
        String dados = "\"descricao\":\"Disco\",\"valorUnitario\":50,\"quantidade\":1";
        for (String item : java.util.List.of(
                referencia + "," + dados,
                "\"tipo\":\"PECA\"," + dados,
                referencia + ",\"tipo\":\"PECA\"",
                referencia + ",\"tipo\":\"PECA\",\"descricao\":\"Disco\",\"valorUnitario\":\"x\",\"quantidade\":1")) {
            assertThatThrownBy(() -> consumer(true).processarMensagem(corpo("OrcamentoGerado", UUID.randomUUID(),
                    "\"tipo\":\"ADENDO\",\"itens\":[{" + item + "}]")))
                    .isInstanceOf(MensagemInvalidaException.class);
        }
        verifyNoInteractions(osService);
    }

    @Test
    void orcamentoInicialIgnoraOsItensMesmoSemTipo() {
        when(osServiceInstance.get()).thenReturn(osService);

        consumer(true).processarMensagem(corpo("OrcamentoGerado", UUID.randomUUID(),
                "\"tipo\":\"INICIAL\",\"itens\":[{\"descricao\":\"Disco\"}]"));

        ArgumentCaptor<OrcamentoGeradoCommand> gerado = ArgumentCaptor.forClass(OrcamentoGeradoCommand.class);
        verify(osService).registrarOrcamentoGerado(gerado.capture());
        assertThat(gerado.getValue().itens()).isEmpty();
    }

    // ───────────── Poll, DLQ e métricas ─────────────

    private Message mensagem(String body, String entregas) {
        var builder = Message.builder().messageId("m-" + UUID.randomUUID()).receiptHandle("rh").body(body);
        if (entregas != null) {
            builder.attributes(Map.of(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT, entregas));
        }
        return builder.build();
    }

    @Test
    void pollNaoFazNadaDesabilitadoOuSemFila() {
        consumer(false).poll();
        new OsInboundSqsConsumer(sqsClient, objectMapper, processedEvents, osServiceInstance, metricas,
                Optional.empty(), Optional.empty(), true, 5).poll();

        org.mockito.Mockito.verifyNoInteractions(sqsClient);
    }

    @Test
    void pollProcessaEExcluiAMensagemOk() {
        var consumer = consumer(true);
        when(osServiceInstance.get()).thenReturn(osService);
        Message ok = mensagem(corpo("PagamentoEstornado", UUID.randomUUID(), ""), "1");
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().messages(ok).build());

        consumer.poll();

        verify(osService).aplicarPagamentoEstornado(any());
        verify(sqsClient).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void mensagemInvalidaVaiDiretoParaADlqComGrupoEMetrica() {
        var consumer = consumer(true);
        Message ruim = mensagem("{\"eventId\":\"" + UUID.randomUUID() + "\",\"osUuid\":\"" + osUuid + "\"}", "1");
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().messages(ruim).build());

        consumer.poll();

        ArgumentCaptor<SendMessageRequest> captor = ArgumentCaptor.forClass(SendMessageRequest.class);
        verify(sqsClient).sendMessage(captor.capture());
        assertThat(captor.getValue().queueUrl()).isEqualTo("http://sqs/os-inbound-dlq.fifo");
        assertThat(captor.getValue().messageGroupId()).isEqualTo(osUuid.toString());
        assertThat(captor.getValue().messageDeduplicationId()).isEqualTo(ruim.messageId());
        verify(sqsClient).deleteMessage(any(DeleteMessageRequest.class));
        assertThat(registry.get(EventosMetricas.MENSAGEM_INVALIDA).counter().count()).isEqualTo(1.0);
    }

    @Test
    void mensagemInvalidaIlegivelUsaGrupoGenericoEFalhaNaDlqMantemAMensagemNaFila() {
        var consumer = consumer(true);
        Message ruim = mensagem("{lixo", null);
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().messages(ruim).build());
        doThrow(new RuntimeException("dlq fora")).when(sqsClient).sendMessage(any(SendMessageRequest.class));

        consumer.poll();

        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
        assertThat(registry.get(EventosMetricas.MENSAGEM_INVALIDA).counter().count()).isEqualTo(1.0);
    }

    @Test
    void semDlqConfiguradaAMensagemInvalidaFicaParaARedrivePolicy() {
        var consumer = new OsInboundSqsConsumer(sqsClient, objectMapper, processedEvents, osServiceInstance, metricas,
                Optional.of("http://sqs/in"), Optional.empty(), true, 5);
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().messages(mensagem("{}", "1")).build());

        consumer.poll();

        verify(sqsClient, never()).sendMessage(any(SendMessageRequest.class));
        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void falhaDeProcessamentoNaoExcluiEContaMetricaSoNaUltimaEntrega() {
        var consumer = consumer(true);
        when(osServiceInstance.get()).thenReturn(osService);
        doThrow(new IllegalStateException("banco fora")).when(osService).aplicarPagamentoEstornado(any());
        Message primeira = mensagem(corpo("PagamentoEstornado", UUID.randomUUID(), ""), "1");
        Message ultima = mensagem(corpo("PagamentoEstornado", UUID.randomUUID(), ""), "5");
        Message semAtributo = mensagem(corpo("PagamentoEstornado", UUID.randomUUID(), ""), "abc");
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().messages(primeira, semAtributo).build())
                .thenReturn(ReceiveMessageResponse.builder().messages(ultima).build());

        consumer.poll();
        assertThat(registry.find(EventosMetricas.FALHA_DEFINITIVA).counter()).isNull();
        consumer.poll();

        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
        assertThat(registry.get(EventosMetricas.FALHA_DEFINITIVA).tag("origem", "dlq").counter().count())
                .isEqualTo(1.0);
    }
}

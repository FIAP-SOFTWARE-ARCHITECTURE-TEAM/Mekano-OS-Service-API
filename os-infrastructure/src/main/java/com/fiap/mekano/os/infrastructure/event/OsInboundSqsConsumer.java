package com.fiap.mekano.os.infrastructure.event;

import java.util.HashMap;
import java.util.Map;
import com.fiap.mekano.os.infrastructure.observability.Rastreamento;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import io.quarkus.logging.Log;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.transaction.Transactional;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

/**
 * Consumidor idempotente da fila SQS de entrada ({@code os-inbound.fifo}).
 *
 * <p>Trata os eventos da Saga coreografada (RN-049): {@code OrcamentoGerado/Aprovado/Reprovado/Expirado}
 * e {@code PagamentoConfirmado/Estornado/CobrancaFalhou} (Billing), {@code ExecucaoFinalizada} (Execution)
 * e {@code ReservaPecasRecusada} (Supplies). A mudança de negócio e o registro em {@code processed_events}
 * acontecem na <b>mesma transação</b>, <b>depois</b> de aplicar (RN-008): reenvio de evento ainda não
 * aplicado é processado; o já aplicado é ignorado.
 *
 * <p>Mensagem inválida (JSON ilegível, {@code eventId} ou {@code osUuid} ausentes) vai direto à DLQ, sem
 * reentrega (RN-047). Falha definitiva (entregas esgotadas) gera log e métrica (RN-048). Tipos
 * desconhecidos são ignorados e registrados.
 */
@ApplicationScoped
public class OsInboundSqsConsumer {

    private final SqsClient sqsClient;
    private final ObjectMapper objectMapper;
    private final ProcessedEventsPort processedEvents;
    private final Instance<OrdemDeServicoServicePort> osServiceInstance;
    private final EventosMetricas metricas;
    private final String queueUrl;
    private final String dlqUrl;
    private final boolean consumerEnabled;
    private final int maxReceiveCount;

    @SuppressWarnings("java:S107")
    public OsInboundSqsConsumer(
            SqsClient sqsClient,
            ObjectMapper objectMapper,
            ProcessedEventsPort processedEvents,
            Instance<OrdemDeServicoServicePort> osServiceInstance,
            EventosMetricas metricas,
            @ConfigProperty(name = "mekano.events.inbound-queue-url") Optional<String> queueUrl,
            @ConfigProperty(name = "mekano.events.inbound-dlq-url") Optional<String> dlqUrl,
            @ConfigProperty(name = "mekano.events.consumer-enabled", defaultValue = "false") boolean consumerEnabled,
            @ConfigProperty(name = "mekano.events.max-receive-count", defaultValue = "5") int maxReceiveCount) {
        this.sqsClient = sqsClient;
        this.objectMapper = objectMapper;
        this.processedEvents = processedEvents;
        this.osServiceInstance = osServiceInstance;
        this.metricas = metricas;
        this.queueUrl = queueUrl.orElse("");
        this.dlqUrl = dlqUrl.orElse("");
        this.consumerEnabled = consumerEnabled;
        this.maxReceiveCount = maxReceiveCount;
    }

    @Scheduled(every = "${mekano.events.sqs-poll-interval:5s}")
    public void poll() {
        if (!consumerEnabled || queueUrl.isBlank()) {
            return;
        }
        List<Message> messages = sqsClient.receiveMessage(ReceiveMessageRequest.builder()
                .queueUrl(queueUrl)
                .maxNumberOfMessages(10)
                .waitTimeSeconds(1)
                .messageSystemAttributeNames(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT)
                .messageAttributeNames("All")
                .build()).messages();

        for (Message message : messages) {
            Rastreamento.consumir("os-inbound", atributosDe(message), message.body(), message.messageId(), () -> {
                tratar(message);
                return null;
            });
        }
    }

    private static Map<String, String> atributosDe(Message message) {
        Map<String, String> atributos = new HashMap<>();
        message.messageAttributes().forEach((nome, valor) -> {
            if (valor.stringValue() != null) {
                atributos.put(nome, valor.stringValue());
            }
        });
        return atributos;
    }

    void tratar(Message message) {
        try {
            processarMensagem(message.body());
            excluir(message);
        } catch (MensagemInvalidaException e) {
            metricas.mensagemInvalida();
            Log.errorf("Mensagem inválida %s enviada à DLQ sem reentrega (ERR-015): %s",
                    message.messageId(), e.getMessage());
            if (enviarParaDlq(message)) {
                excluir(message);
            }
        } catch (Exception e) {
            registrarFalha(message, e);
        }
    }

    /** Aplica o evento e grava {@code processed_events} na mesma transação (RN-008). */
    @Transactional
    public void processarMensagem(String rawBody) {
        JsonNode payload = extrairPayload(rawBody);
        UUID eventId = uuidObrigatorio(payload, "eventId");
        UUID osUuid = uuidObrigatorio(payload, "osUuid");
        String eventType = texto(payload, "eventType");
        if (eventType == null) {
            throw new MensagemInvalidaException("Evento inválido: eventType ausente");
        }
        if (processedEvents.alreadyProcessed(eventId)) {
            return;
        }

        OrdemDeServicoServicePort os = osServiceInstance.get();
        switch (eventType) {
            case "OrcamentoGerado" -> os.registrarOrcamentoGerado(new OrcamentoGeradoCommand(
                    eventId, osUuid, uuid(payload, "orcamentoUuid"), tipo(payload),
                    uuid(payload, "substituiOrcamentoUuid"), itensOrcamento(payload, tipo(payload))));
            case "OrcamentoAprovado" -> os.registrarOrcamentoAprovado(decisao(payload, eventId, osUuid));
            case "OrcamentoReprovado" -> os.registrarOrcamentoReprovado(decisao(payload, eventId, osUuid));
            case "OrcamentoExpirado" -> os.registrarOrcamentoExpirado(decisao(payload, eventId, osUuid));
            case "PagamentoConfirmado" -> os.aplicarPagamentoConfirmado(new PagamentoConfirmadoCommand(
                    eventId, osUuid, booleano(payload, "entregaLiberada", true)));
            case "PagamentoEstornado" -> os.aplicarPagamentoEstornado(new EventoOsCommand(eventId, osUuid));
            case "CobrancaFalhou" -> os.compensarCobrancaFalhou(new EventoOsCommand(eventId, osUuid));
            case "ExecucaoFinalizada" -> os.finalizarPorExecucao(new ExecucaoFinalizadaCommand(
                    eventId, osUuid, instante(payload, "finalizadaEm"), texto(payload, "observacao")));
            case "ReservaPecasRecusada" -> os.compensarReservaRecusada(new ReservaPecasRecusadaCommand(
                    eventId, osUuid, uuid(payload, "orcamentoUuid"), tipo(payload), itensRecusados(payload)));
            default -> {
                Log.warnf("Evento de tipo desconhecido ignorado pela OS: %s (eventId=%s)", eventType, eventId);
                return;
            }
        }
        processedEvents.markProcessed(eventId, eventType);
    }

    // ───────────── Interpretação do payload ─────────────

    private JsonNode extrairPayload(String rawBody) {
        try {
            JsonNode root = objectMapper.readTree(rawBody);
            if (root == null || !root.isObject()) {
                throw new MensagemInvalidaException("Payload JSON inválido: objeto esperado");
            }
            if (root.has("Message") && root.get("Message").isTextual()) {
                JsonNode interno = objectMapper.readTree(root.get("Message").asText());
                if (interno == null || !interno.isObject()) {
                    throw new MensagemInvalidaException("Payload JSON inválido: Message não é um objeto");
                }
                return interno;
            }
            return root;
        } catch (MensagemInvalidaException e) {
            throw e;
        } catch (Exception e) {
            throw new MensagemInvalidaException("Payload JSON inválido: " + e.getMessage(), e);
        }
    }

    private DecisaoOrcamentoCommand decisao(JsonNode payload, UUID eventId, UUID osUuid) {
        return new DecisaoOrcamentoCommand(
                eventId, osUuid, uuid(payload, "orcamentoUuid"), tipo(payload), texto(payload, "motivo"));
    }

    private TipoOrcamento tipo(JsonNode payload) {
        try {
            return TipoOrcamento.de(texto(payload, "tipo"));
        } catch (IllegalArgumentException e) {
            throw new MensagemInvalidaException("Evento inválido: tipo desconhecido " + texto(payload, "tipo"), e);
        }
    }

    /**
     * Só o adendo leva itens para a OS; no inicial eles são ignorados (a OS já tem os do diagnóstico).
     * Item de adendo incompleto não se corrige com reentrega: vai direto à DLQ (RN-047).
     */
    private List<OrcamentoGeradoCommand.ItemOrcamento> itensOrcamento(JsonNode payload, TipoOrcamento tipoOrcamento) {
        if (tipoOrcamento != TipoOrcamento.ADENDO) {
            return List.of();
        }
        List<OrcamentoGeradoCommand.ItemOrcamento> itens = new ArrayList<>();
        for (JsonNode item : array(payload, "itens")) {
            UUID referenciaUuid = uuidObrigatorio(item, "referenciaUuid");
            TipoItemOs tipoItem = tipoItem(item);
            String descricao = texto(item, "descricao");
            BigDecimal valorUnitario = valorUnitario(item);
            long quantidade = item.path("quantidade").asLong(0);
            if (descricao == null || valorUnitario == null || valorUnitario.signum() <= 0 || quantidade <= 0) {
                throw new MensagemInvalidaException(
                        "Evento inválido: item de adendo sem descricao, valorUnitario ou quantidade válidos");
            }
            itens.add(new OrcamentoGeradoCommand.ItemOrcamento(
                    referenciaUuid, tipoItem, descricao, valorUnitario, quantidade));
        }
        return itens;
    }

    private static TipoItemOs tipoItem(JsonNode item) {
        String valor = texto(item, "tipo");
        if (valor == null) {
            throw new MensagemInvalidaException("Evento inválido: item de adendo sem tipo");
        }
        try {
            return TipoItemOs.valueOf(valor);
        } catch (IllegalArgumentException e) {
            throw new MensagemInvalidaException("Evento inválido: tipo de item desconhecido " + valor, e);
        }
    }

    private static BigDecimal valorUnitario(JsonNode item) {
        try {
            return decimal(item, "valorUnitario");
        } catch (NumberFormatException e) {
            throw new MensagemInvalidaException("Evento inválido: valorUnitario não numérico", e);
        }
    }

    private List<ReservaPecasRecusadaCommand.ItemRecusado> itensRecusados(JsonNode payload) {
        List<ReservaPecasRecusadaCommand.ItemRecusado> itens = new ArrayList<>();
        for (JsonNode item : array(payload, "itens")) {
            itens.add(new ReservaPecasRecusadaCommand.ItemRecusado(uuid(item, "pecaUuid"), texto(item, "motivo")));
        }
        return itens;
    }

    private static Iterable<JsonNode> array(JsonNode node, String campo) {
        JsonNode valor = node.get(campo);
        return valor != null && valor.isArray() ? valor : List.of();
    }

    private static String texto(JsonNode node, String campo) {
        JsonNode valor = node.get(campo);
        return valor == null || valor.isNull() || valor.asText().isBlank() ? null : valor.asText();
    }

    private static UUID uuid(JsonNode node, String campo) {
        String valor = texto(node, campo);
        if (valor == null) {
            return null;
        }
        try {
            return UUID.fromString(valor);
        } catch (IllegalArgumentException e) {
            throw new MensagemInvalidaException("Evento inválido: " + campo + " não é um UUID", e);
        }
    }

    private static UUID uuidObrigatorio(JsonNode node, String campo) {
        UUID valor = uuid(node, campo);
        if (valor == null) {
            throw new MensagemInvalidaException("Evento inválido: " + campo + " ausente");
        }
        return valor;
    }

    private static boolean booleano(JsonNode node, String campo, boolean padrao) {
        JsonNode valor = node.get(campo);
        return valor == null || valor.isNull() ? padrao : valor.asBoolean(padrao);
    }

    private static BigDecimal decimal(JsonNode node, String campo) {
        JsonNode valor = node.get(campo);
        if (valor == null || valor.isNull()) {
            return null;
        }
        return valor.isNumber() ? valor.decimalValue() : new BigDecimal(valor.asText());
    }

    /** Aceita {@code YYYY-MM-DDTHH:mm:ssZ} (contrato) e o formato local sem fuso do Execution; devolve UTC. */
    static LocalDateTime instante(JsonNode node, String campo) {
        String valor = texto(node, campo);
        if (valor == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(valor).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException e) {
            try {
                return LocalDateTime.parse(valor);
            } catch (DateTimeParseException e2) {
                throw new MensagemInvalidaException("Evento inválido: " + campo + " em formato desconhecido", e2);
            }
        }
    }

    // ───────────── Falhas e DLQ ─────────────

    private boolean enviarParaDlq(Message message) {
        if (dlqUrl.isBlank()) {
            Log.warn("DLQ não configurada (mekano.events.inbound-dlq-url): a mensagem inválida fica para a redrive policy");
            return false;
        }
        try {
            sqsClient.sendMessage(SendMessageRequest.builder()
                    .queueUrl(dlqUrl)
                    .messageBody(message.body())
                    .messageGroupId(grupoDe(message.body()))
                    .messageDeduplicationId(message.messageId())
                    .build());
            return true;
        } catch (Exception e) {
            Log.errorf("Falha ao enviar a mensagem inválida %s à DLQ: %s", message.messageId(), e.getMessage());
            return false;
        }
    }

    private String grupoDe(String body) {
        try {
            UUID osUuid = uuid(extrairPayload(body), "osUuid");
            return osUuid != null ? osUuid.toString() : "invalida";
        } catch (RuntimeException e) {
            return "invalida";
        }
    }

    private void registrarFalha(Message message, Exception e) {
        int entregas = entregas(message);
        Log.warnf("Erro ao processar mensagem SQS %s (entrega %d de %d): %s",
                message.messageId(), entregas, maxReceiveCount, e.getMessage());
        if (entregas >= maxReceiveCount) {
            metricas.falhaDefinitivaDlq();
            Log.errorf("Falha definitiva ao processar a mensagem %s da OS %s: %s",
                    message.messageId(), osUuidDe(message.body()), e.getMessage());
        }
    }

    private int entregas(Message message) {
        String valor = message.attributes() == null
                ? null : message.attributes().get(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT);
        try {
            return valor == null ? 1 : Integer.parseInt(valor);
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    private String osUuidDe(String body) {
        try {
            UUID osUuid = uuid(extrairPayload(body), "osUuid");
            return String.valueOf(osUuid);
        } catch (RuntimeException e) {
            return "desconhecida";
        }
    }

    private void excluir(Message message) {
        sqsClient.deleteMessage(DeleteMessageRequest.builder()
                .queueUrl(queueUrl)
                .receiptHandle(message.receiptHandle())
                .build());
    }
}

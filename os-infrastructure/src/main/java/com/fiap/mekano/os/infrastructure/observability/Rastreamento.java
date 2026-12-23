package com.fiap.mekano.os.infrastructure.observability;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.jboss.logging.MDC;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;

/**
 * Leva o contexto W3C do trace e o {@code X-Correlation-Id} atraves das filas SNS/SQS (RN-056).
 * Os atributos das mensagens sao {@code traceparent} e {@code X-Correlation-Id}; o outbox guarda os
 * dois no registro, porque a publicacao acontece depois, em outra thread.
 */
public final class Rastreamento {

    public static final String ATRIBUTO_TRACEPARENT = "traceparent";
    public static final String ATRIBUTO_CORRELACAO = "X-Correlation-Id";
    public static final String MDC_CORRELACAO = "correlationId";

    private static final String INSTRUMENTACAO = "mekano.mensageria";
    private static final Pattern CORRELACAO_VALIDA = Pattern.compile("[A-Za-z0-9._-]{1,100}");
    private static final ObjectMapper JSON = new ObjectMapper();

    private static final TextMapGetter<Map<String, String>> LEITOR = new TextMapGetter<>() {
        @Override
        public Iterable<String> keys(Map<String, String> atributos) {
            return atributos.keySet();
        }

        @Override
        public String get(Map<String, String> atributos, String chave) {
            return atributos == null ? null : atributos.get(chave);
        }
    };

    private Rastreamento() {
    }

    /** {@code traceparent} do trace corrente; {@code null} quando nao ha trace. */
    public static String traceparentAtual() {
        Map<String, String> atributos = new HashMap<>();
        W3CTraceContextPropagator.getInstance().inject(Context.current(), atributos, Map::put);
        return atributos.get(ATRIBUTO_TRACEPARENT);
    }

    /** Identificador de correlacao do MDC; {@code null} quando nao ha. */
    public static String correlacaoAtual() {
        Object valor = MDC.get(MDC_CORRELACAO);
        return valor == null ? null : valor.toString();
    }

    /**
     * Publica uma mensagem dentro de um span PRODUCER filho do trace guardado no outbox.
     *
     * @param destino    nome curto do topico ou da fila
     * @param envio      recebe os atributos (texto) a acrescentar a mensagem
     */
    public static void publicar(String destino, String traceparent, String correlacao,
                                Consumer<Map<String, String>> envio) {
        Map<String, String> guardado = traceparent == null
                ? Map.of() : Map.of(ATRIBUTO_TRACEPARENT, traceparent);
        String correlacaoValida = valida(correlacao);
        emSpan(destino + " publish", SpanKind.PRODUCER, destino, extrair(guardado), correlacaoValida, () -> {
            Map<String, String> atributos = new HashMap<>();
            W3CTraceContextPropagator.getInstance().inject(Context.current(), atributos, Map::put);
            if (correlacaoValida != null) {
                atributos.put(ATRIBUTO_CORRELACAO, correlacaoValida);
            }
            envio.accept(atributos);
            return null;
        });
    }

    /**
     * Trata uma mensagem recebida dentro de um span CONSUMER ligado ao trace de quem publicou.
     * Aceita os atributos do SQS (entrega crua) e os do envelope SNS no corpo.
     */
    public static <T> T consumir(String fila, Map<String, String> atributos, String corpo, String idMensagem,
                                 Supplier<T> tratamento) {
        Map<String, String> efetivos = new HashMap<>(atributosDoEnvelope(corpo));
        efetivos.putAll(atributos);
        String correlacao = valida(efetivos.get(ATRIBUTO_CORRELACAO));
        if (correlacao == null) {
            correlacao = valida(idMensagem);
        }
        return emSpan(fila + " process", SpanKind.CONSUMER, fila, extrair(efetivos), correlacao, tratamento);
    }

    private static <T> T emSpan(String nome, SpanKind tipo, String destino, Context pai, String correlacao,
                                Supplier<T> trabalho) {
        Span span = GlobalOpenTelemetry.getTracer(INSTRUMENTACAO)
                .spanBuilder(nome)
                .setParent(pai)
                .setSpanKind(tipo)
                .setAttribute("messaging.system", "aws_sqs")
                .setAttribute("messaging.destination.name", destino)
                .startSpan();
        Object anterior = MDC.get(MDC_CORRELACAO);
        if (correlacao != null) {
            MDC.put(MDC_CORRELACAO, correlacao);
            span.setAttribute("mekano.correlation_id", correlacao);
        }
        try (Scope ignorado = span.makeCurrent()) {
            return trabalho.get();
        } catch (RuntimeException e) {
            span.setStatus(StatusCode.ERROR, e.getClass().getSimpleName());
            throw e;
        } finally {
            span.end();
            if (anterior == null) {
                MDC.remove(MDC_CORRELACAO);
            } else {
                MDC.put(MDC_CORRELACAO, anterior);
            }
        }
    }

    private static Context extrair(Map<String, String> atributos) {
        return W3CTraceContextPropagator.getInstance().extract(Context.root(), atributos, LEITOR);
    }

    private static String valida(String correlacao) {
        return correlacao != null && CORRELACAO_VALIDA.matcher(correlacao).matches() ? correlacao : null;
    }

    private static Map<String, String> atributosDoEnvelope(String corpo) {
        if (corpo == null || !corpo.contains("MessageAttributes")) {
            return Map.of();
        }
        try {
            Map<String, String> atributos = new HashMap<>();
            JsonNode raiz = JSON.readTree(corpo);
            raiz.path("MessageAttributes").properties().forEach(entrada ->
                    atributos.put(entrada.getKey(), entrada.getValue().path("Value").asText()));
            return atributos;
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }
}

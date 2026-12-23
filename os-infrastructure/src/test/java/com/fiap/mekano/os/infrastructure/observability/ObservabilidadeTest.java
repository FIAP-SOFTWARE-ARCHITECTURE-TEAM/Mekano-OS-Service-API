package com.fiap.mekano.os.infrastructure.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SdkTracerProvider;

class ObservabilidadeTest {

    @Test
    void queryStringNaoVaiParaOsSpans() {
        try (SdkTracerProvider provedor = SdkTracerProvider.builder()
                .addSpanProcessor(new RedacaoSpanProcessor()).build()) {
            Span span = provedor.get("teste").spanBuilder("GET")
                    .setAttribute(RedacaoSpanProcessor.URL_QUERY, "nome=Fulano")
                    .setAttribute(RedacaoSpanProcessor.URL_FULL, "http://x/api?nome=Fulano")
                    .startSpan();

            ReadableSpan lido = (ReadableSpan) span;
            assertEquals("REDACTED", lido.getAttribute(RedacaoSpanProcessor.URL_QUERY));
            assertEquals("http://x/api?REDACTED", lido.getAttribute(RedacaoSpanProcessor.URL_FULL));
            span.end();
        }
    }

    @Test
    void latenciaHttpPublicaBuckets() {
        SimpleMeterRegistry registro = new SimpleMeterRegistry();
        registro.config().meterFilter(new HistogramaHttp().histogramaDeLatencia());

        Timer http = registro.timer("http.server.requests");
        Timer outro = registro.timer("outro.tempo");
        http.record(80, TimeUnit.MILLISECONDS);

        assertTrue(http.takeSnapshot().histogramCounts().length > 0);
        assertEquals(0, outro.takeSnapshot().histogramCounts().length);
    }
}

package com.fiap.mekano.os.infrastructure.observability;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import jakarta.enterprise.context.ApplicationScoped;

/**
 * Tira a query string dos spans HTTP antes de exportar: filtros como nome de cliente, placa ou
 * identificador de pagamento nao podem ir para o Tempo (SECURITY.md, RN-056).
 */
@ApplicationScoped
public class RedacaoSpanProcessor implements SpanProcessor {

    static final AttributeKey<String> URL_QUERY = AttributeKey.stringKey("url.query");
    static final AttributeKey<String> URL_FULL = AttributeKey.stringKey("url.full");
    static final String OCULTO = "REDACTED";

    @Override
    public void onStart(Context contexto, ReadWriteSpan span) {
        String query = span.getAttribute(URL_QUERY);
        if (query != null && !query.isEmpty()) {
            span.setAttribute(URL_QUERY, OCULTO);
        }
        String url = span.getAttribute(URL_FULL);
        if (url != null && url.indexOf('?') >= 0) {
            span.setAttribute(URL_FULL, url.substring(0, url.indexOf('?') + 1) + OCULTO);
        }
    }

    @Override
    public boolean isStartRequired() {
        return true;
    }

    @Override
    public void onEnd(ReadableSpan span) {
        // nada a fazer: a redacao acontece na abertura do span
    }

    @Override
    public boolean isEndRequired() {
        return false;
    }
}

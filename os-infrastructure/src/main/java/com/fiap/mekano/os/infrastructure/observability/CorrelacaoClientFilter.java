package com.fiap.mekano.os.infrastructure.observability;

import java.io.IOException;

import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;
import jakarta.ws.rs.ext.Provider;

/** Propaga o {@code X-Correlation-Id} nas chamadas REST a outros servicos (RN-056). */
@Provider
public class CorrelacaoClientFilter implements ClientRequestFilter {

    @Override
    public void filter(ClientRequestContext requisicao) throws IOException {
        String correlacao = Rastreamento.correlacaoAtual();
        if (correlacao != null && !requisicao.getHeaders().containsKey(Rastreamento.ATRIBUTO_CORRELACAO)) {
            requisicao.getHeaders().putSingle(Rastreamento.ATRIBUTO_CORRELACAO, correlacao);
        }
    }
}

package com.fiap.mekano.os.infrastructure.client;

import java.util.List;

import org.eclipse.microprofile.rest.client.ext.ClientHeadersFactory;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;

/**
 * Autentica as chamadas ao Registry com o token de serviço {@code service:os} (RN-046): o
 * perfil de quem chamou a OS (ex.: {@code service:execution}) não vale no Registry. Só sem
 * segredo configurado (desenvolvimento local) o {@code Authorization} recebido é repassado.
 */
@ApplicationScoped
public class AuthorizationHeaderFactory implements ClientHeadersFactory {

    private final ServiceTokenProvider tokens;

    @Inject
    public AuthorizationHeaderFactory(ServiceTokenProvider tokens) {
        this.tokens = tokens;
    }

    @Override
    public MultivaluedMap<String, String> update(MultivaluedMap<String, String> incomingHeaders,
                                                 MultivaluedMap<String, String> clientOutgoingHeaders) {
        MultivaluedMap<String, String> headers = new MultivaluedHashMap<>();
        var serviceToken = tokens.token();
        if (serviceToken.isPresent()) {
            headers.putSingle(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken.get());
        } else if (incomingHeaders != null) {
            List<String> auth = incomingHeaders.get(HttpHeaders.AUTHORIZATION);
            if (auth != null && !auth.isEmpty()) {
                headers.put(HttpHeaders.AUTHORIZATION, auth);
            }
        }
        return headers;
    }
}

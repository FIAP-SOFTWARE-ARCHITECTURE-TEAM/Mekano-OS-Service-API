package com.fiap.mekano.os.infrastructure.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.fiap.mekano.os.domain.exception.AppException;

import jakarta.interceptor.InvocationContext;
import jakarta.ws.rs.WebApplicationException;

class ChamadaRegistryInterceptorTest {

    private final AtomicInteger logins = new AtomicInteger();
    private final AuthServiceRestClient auth =
            credentials -> new AuthServiceRestClient.Token("token-" + logins.incrementAndGet(), 900);

    private static InvocationContext recusa(int status) throws Exception {
        InvocationContext contexto = mock(InvocationContext.class);
        when(contexto.proceed()).thenThrow(new WebApplicationException(status));
        return contexto;
    }

    @ParameterizedTest
    @ValueSource(ints = { 401, 403 })
    void recusaDoTokenDeServicoVira503EDescartaOTokenEmCache(int status) throws Exception {
        var tokens = new ServiceTokenProvider(auth, "os", Optional.of("segredo"));
        assertThat(tokens.token()).contains("token-1");
        var interceptor = new ChamadaRegistryInterceptor(tokens);
        var contexto = recusa(status);

        assertThatThrownBy(() -> interceptor.traduzirFalha(contexto))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getStatus()).isEqualTo(503));
        assertThat(tokens.token()).contains("token-2");
    }

    @ParameterizedTest
    @ValueSource(ints = { 401, 403 })
    void semTokenDeServicoARecusaEDoUsuarioESegueComoVeio(int status) throws Exception {
        var interceptor = new ChamadaRegistryInterceptor(new ServiceTokenProvider(auth, "os", Optional.empty()));
        var contexto = recusa(status);

        assertThatThrownBy(() -> interceptor.traduzirFalha(contexto))
                .isInstanceOfSatisfying(WebApplicationException.class,
                        e -> assertThat(e.getResponse().getStatus()).isEqualTo(status));
    }

    @ParameterizedTest
    @ValueSource(ints = { 400, 409 })
    void demais4xxSeguemSemDescartarOToken(int status) throws Exception {
        var tokens = new ServiceTokenProvider(auth, "os", Optional.of("segredo"));
        tokens.token();
        var interceptor = new ChamadaRegistryInterceptor(tokens);
        var contexto = recusa(status);

        assertThatThrownBy(() -> interceptor.traduzirFalha(contexto)).isInstanceOf(WebApplicationException.class);
        assertThat(tokens.token()).contains("token-1");
    }
}

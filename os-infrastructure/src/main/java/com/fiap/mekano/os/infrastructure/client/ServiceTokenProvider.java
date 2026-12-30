package com.fiap.mekano.os.infrastructure.client;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.rest.client.inject.RestClient;

import com.fiap.mekano.os.domain.exception.AppException;
import com.fiap.mekano.os.domain.exception.Messages;

import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Obtém e guarda em cache o token {@code service:os} (RN-046, RN-063). Sem segredo
 * configurado (ambiente local sem função de login) não há token de serviço.
 */
@ApplicationScoped
public class ServiceTokenProvider {

    private static final long MARGEM_SEGUNDOS = 30;

    private final AuthServiceRestClient authClient;
    private final String identificador;
    private final Optional<String> segredo;
    private final Clock relogio;

    private String token;
    private Instant validoAte = Instant.MIN;

    @Inject
    public ServiceTokenProvider(@RestClient AuthServiceRestClient authClient,
                                @ConfigProperty(name = "mekano.auth.service-id", defaultValue = "os") String identificador,
                                @ConfigProperty(name = "mekano.auth.service-secret") Optional<String> segredo) {
        this(authClient, identificador, segredo, Clock.systemUTC());
    }

    ServiceTokenProvider(AuthServiceRestClient authClient, String identificador, Optional<String> segredo,
                         Clock relogio) {
        this.authClient = authClient;
        this.identificador = identificador;
        this.segredo = segredo.filter(s -> !s.isBlank());
        this.relogio = relogio;
    }

    /** Indica se o Registry é chamado com o token de serviço (há segredo configurado). */
    public boolean configurado() {
        return segredo.isPresent();
    }

    /** Descarta o token em cache; a próxima chamada faz um novo login. */
    public synchronized void invalidar() {
        token = null;
    }

    public synchronized Optional<String> token() {
        if (segredo.isEmpty()) {
            return Optional.empty();
        }
        Instant agora = relogio.instant();
        if (token == null || !agora.isBefore(validoAte)) {
            var resposta = login(segredo.get());
            token = resposta.accessToken();
            validoAte = agora.plusSeconds(resposta.expiresIn() - MARGEM_SEGUNDOS);
        }
        return Optional.of(token);
    }

    /**
     * Qualquer recusa do login, inclusive 4xx, é falha de dependência (ERR-078). Se o 404 da
     * função de login subisse, os adaptadores o leriam como cadastro inexistente.
     */
    private AuthServiceRestClient.Token login(String chave) {
        try {
            return authClient.login(new AuthServiceRestClient.Credentials(identificador, chave));
        } catch (RuntimeException e) {
            Log.warnf(e, "Falha ao obter o token de serviço: %s", e.getMessage());
            throw AppException.unavailable(Messages.get("dependencia.indisponivel"));
        }
    }
}

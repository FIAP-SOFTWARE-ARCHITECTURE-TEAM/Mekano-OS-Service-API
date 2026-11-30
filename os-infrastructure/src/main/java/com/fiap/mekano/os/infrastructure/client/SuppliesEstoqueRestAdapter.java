package com.fiap.mekano.os.infrastructure.client;

import java.util.UUID;

import org.eclipse.microprofile.faulttolerance.CircuitBreaker;
import org.eclipse.microprofile.faulttolerance.Retry;
import org.eclipse.microprofile.faulttolerance.Timeout;
import org.eclipse.microprofile.rest.client.inject.RestClient;

import com.fiap.mekano.os.domain.exception.AppException;
import com.fiap.mekano.os.domain.exception.Messages;
import com.fiap.mekano.os.domain.port.out.EstoquePort;
import com.fiap.mekano.os.infrastructure.client.dto.MovimentarEstoqueClientRequest;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

@ApplicationScoped
public class SuppliesEstoqueRestAdapter implements EstoquePort {

    private final SuppliesApiRestClient client;

    public SuppliesEstoqueRestAdapter(@RestClient SuppliesApiRestClient client) {
        this.client = client;
    }

    @Override
    @Retry(maxRetries = 2, delay = 200, abortOn = AppException.class)
    @Timeout(3000)
    @CircuitBreaker(requestVolumeThreshold = 4, failureRatio = 0.5, delay = 5000, skipOn = AppException.class)
    public void reservarPeca(UUID osUuid, UUID pecaUuid, long quantidade) {
        enviarMovimento(osUuid, pecaUuid, "RESERVA", quantidade);
    }

    @Override
    @Retry(maxRetries = 2, delay = 200, abortOn = AppException.class)
    @Timeout(3000)
    @CircuitBreaker(requestVolumeThreshold = 4, failureRatio = 0.5, delay = 5000, skipOn = AppException.class)
    public void consumirPeca(UUID osUuid, UUID pecaUuid, long quantidade) {
        enviarMovimento(osUuid, pecaUuid, "CONSUMO", quantidade);
    }

    @Override
    @Retry(maxRetries = 2, delay = 200, abortOn = AppException.class)
    @Timeout(3000)
    @CircuitBreaker(requestVolumeThreshold = 4, failureRatio = 0.5, delay = 5000, skipOn = AppException.class)
    public void liberarReservaPeca(UUID osUuid, UUID pecaUuid, long quantidade) {
        enviarMovimento(osUuid, pecaUuid, "LIBERACAO", quantidade);
    }

    private void enviarMovimento(UUID osUuid, UUID pecaUuid, String tipo, long quantidade) {
        String key = "os:" + osUuid + ":" + tipo.toLowerCase() + ":" + pecaUuid;
        var req = new MovimentarEstoqueClientRequest(pecaUuid, tipo, quantidade, "EXTERNO", osUuid, key);
        try (var ignored = client.movimentar(req)) {
            // 200 (idempotente) ou 201 (aplicado)
        } catch (WebApplicationException e) {
            if (e.getResponse() != null && e.getResponse().getStatus() == 409) {
                throw AppException.conflict(Messages.get("os.estoque.insuficiente", pecaUuid));
            }
            throw e;
        }
    }
}

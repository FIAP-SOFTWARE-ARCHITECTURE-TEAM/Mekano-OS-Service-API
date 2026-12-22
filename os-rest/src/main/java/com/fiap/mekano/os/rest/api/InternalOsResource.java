package com.fiap.mekano.os.rest.api;

import java.util.UUID;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.fiap.mekano.os.domain.port.in.OrdemDeServicoServicePort;
import com.fiap.mekano.os.rest.api.dto.NaoEncerradasResponse;

import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.RequestScoped;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

/**
 * Rotas internas entre serviços (token de serviço). {@code GET /internal/os/nao-encerradas} é consumida
 * pelo Registry antes de excluir cliente ou peça (RN-031); rota e forma propostas (API_CONTRACTS §1.15).
 */
@Path("/internal/os")
@RequestScoped
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Interno", description = "Rotas entre serviços")
public class InternalOsResource {

    static final String SERVICO_REGISTRY = "service:registry";

    private final OrdemDeServicoServicePort osService;

    public InternalOsResource(OrdemDeServicoServicePort osService) {
        this.osService = osService;
    }

    @GET
    @Path("/nao-encerradas")
    @RolesAllowed(SERVICO_REGISTRY)
    @Operation(summary = "Há OS fora de Entregue e Cancelada para o cliente ou a peça? (Registry)")
    public NaoEncerradasResponse naoEncerradas(@QueryParam("clienteUuid") UUID clienteUuid,
                                               @QueryParam("pecaUuid") UUID pecaUuid) {
        long total = osService.contarNaoEncerradas(clienteUuid, pecaUuid);
        return new NaoEncerradasResponse(total > 0, total);
    }
}

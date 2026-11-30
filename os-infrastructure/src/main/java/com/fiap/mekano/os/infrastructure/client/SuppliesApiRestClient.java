package com.fiap.mekano.os.infrastructure.client;

import org.eclipse.microprofile.rest.client.annotation.RegisterClientHeaders;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import com.fiap.mekano.os.infrastructure.client.dto.MovimentarEstoqueClientRequest;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/** REST Client para movimentação de estoque no Mekano-Supplies (/api/v4). */
@Path("/api/v4/internal/estoque")
@RegisterRestClient(configKey = "supplies-api")
@RegisterClientHeaders(AuthorizationHeaderFactory.class)
public interface SuppliesApiRestClient {

    @POST
    @Path("/movimentos")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    Response movimentar(MovimentarEstoqueClientRequest request);
}

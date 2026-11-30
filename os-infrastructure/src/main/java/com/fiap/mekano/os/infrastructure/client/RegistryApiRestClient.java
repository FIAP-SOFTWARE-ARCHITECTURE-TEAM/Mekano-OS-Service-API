package com.fiap.mekano.os.infrastructure.client;

import java.util.UUID;

import org.eclipse.microprofile.rest.client.annotation.RegisterClientHeaders;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import com.fiap.mekano.os.infrastructure.client.dto.ClienteClientResponse;
import com.fiap.mekano.os.infrastructure.client.dto.PecaClientResponse;
import com.fiap.mekano.os.infrastructure.client.dto.ServicoClientResponse;
import com.fiap.mekano.os.infrastructure.client.dto.VeiculoClientResponse;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;

/** REST Client somente-leitura para consultas ao Mekano-Registry-Service-API (/api/v4). */
@Path("/api/v4")
@RegisterRestClient(configKey = "registry-api")
@RegisterClientHeaders(AuthorizationHeaderFactory.class)
public interface RegistryApiRestClient {

    @GET
    @Path("/clientes/{uuid}")
    ClienteClientResponse getCliente(@PathParam("uuid") UUID uuid);

    @GET
    @Path("/veiculos/{uuid}")
    VeiculoClientResponse getVeiculo(@PathParam("uuid") UUID uuid);

    @GET
    @Path("/servicos/{uuid}")
    ServicoClientResponse getServico(@PathParam("uuid") UUID uuid);

    @GET
    @Path("/pecas/{uuid}")
    PecaClientResponse getPeca(@PathParam("uuid") UUID uuid);
}

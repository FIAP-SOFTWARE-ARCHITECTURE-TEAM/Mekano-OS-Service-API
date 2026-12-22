package com.fiap.mekano.os.rest.api;

import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.UUID;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.fiap.mekano.os.domain.exception.AppException;
import com.fiap.mekano.os.domain.model.OrdemDeServico;
import com.fiap.mekano.os.domain.model.StatusOS;
import com.fiap.mekano.os.domain.port.in.CancelarOSCommand;
import com.fiap.mekano.os.domain.port.in.EntregarOSCommand;
import com.fiap.mekano.os.domain.port.in.FinalizarDiagnosticoCommand;
import com.fiap.mekano.os.domain.port.in.IniciarExecucaoCommand;
import com.fiap.mekano.os.domain.port.in.OrdemDeServicoServicePort;
import com.fiap.mekano.os.rest.api.dto.CreateOrdemDeServicoRequest;
import com.fiap.mekano.os.rest.api.dto.FinalizarDiagnosticoRequest;
import com.fiap.mekano.os.rest.api.dto.IniciarExecucaoRequest;
import com.fiap.mekano.os.rest.api.dto.MotivoRequest;
import com.fiap.mekano.os.rest.api.dto.OrdemDeServicoPageResponse;
import com.fiap.mekano.os.rest.api.dto.OrdemDeServicoResponse;
import com.fiap.mekano.os.rest.api.dto.RecebidoPorRequest;
import com.fiap.mekano.os.rest.api.dto.TempoMedioResponse;
import com.fiap.mekano.os.rest.api.mapper.OrdemDeServicoDtoMapper;

import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.RequestScoped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

/**
 * Resource REST para o ciclo de vida das Ordens de Serviço. Todo endpoint exige JWT (RN-046); a matriz
 * de perfis está em SECURITY §2.2 (o administrador herda recepcionista, mecânico e almoxarife).
 * Transição de estado inválida responde 409 (ADR-004).
 */
@Path("/os")
@RequestScoped
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Ordens de Serviço", description = "Gerenciamento de OS")
public class OrdemDeServicoResource {

    static final String RECEPCIONISTA = "recepcionista";
    static final String MECANICO = "mecanico";
    static final String ALMOXARIFE = "almoxarife";
    static final String CLIENTE = "cliente";
    static final String SERVICO_EXECUTION = "service:execution";

    private final OrdemDeServicoServicePort osService;
    private final OrdemDeServicoDtoMapper mapper;
    private final SecurityIdentity identity;

    public OrdemDeServicoResource(OrdemDeServicoServicePort osService, OrdemDeServicoDtoMapper mapper,
                                  SecurityIdentity identity) {
        this.osService = osService;
        this.mapper = mapper;
        this.identity = identity;
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(RECEPCIONISTA)
    @Operation(summary = "Criar nova OS")
    @APIResponse(responseCode = "201", description = "OS criada com sucesso")
    public Response create(@NotNull @Valid CreateOrdemDeServicoRequest request, @Context UriInfo uriInfo) {
        OrdemDeServico os = osService.create(mapper.toCommand(request));
        OrdemDeServicoResponse response = mapper.toResponse(os);
        URI location = uriInfo.getAbsolutePathBuilder().path(response.uuid().toString()).build();
        return Response.created(location).entity(response).build();
    }

    @GET
    @RolesAllowed({ RECEPCIONISTA, MECANICO })
    @Operation(summary = "Listar OS (paginado)")
    public Response listAll(
            @QueryParam("page") @DefaultValue("0") int page,
            @QueryParam("size") @DefaultValue("20") int size,
            @QueryParam("sort") @DefaultValue("createdAt,desc") String sort) {
        int tamanho = limitarTamanho(size);
        var content = osService.findAll(page, tamanho, sort).stream().map(mapper::toResponse).toList();
        long total = osService.countAll();
        return Response.ok(pagina(content, page, tamanho, total)).build();
    }

    @GET
    @Path("/filtro")
    @RolesAllowed({ RECEPCIONISTA, MECANICO })
    @Operation(summary = "Listar OS por filtros, na ordem da fila (status e antiguidade, sem finalizadas e entregues)")
    public Response findAllWithFilters(
            @QueryParam("status") StatusOS status,
            @QueryParam("clienteId") UUID clienteId,
            @QueryParam("veiculoId") UUID veiculoId,
            @QueryParam("dataInicio") LocalDate dataInicio,
            @QueryParam("dataFim") LocalDate dataFim,
            @QueryParam("page") @DefaultValue("0") int page,
            @QueryParam("size") @DefaultValue("20") int size) {
        LocalDateTime inicio = dataInicio != null ? dataInicio.atStartOfDay() : null;
        LocalDateTime fim = dataFim != null ? dataFim.atTime(LocalTime.MAX) : null;
        int tamanho = limitarTamanho(size);
        var content = osService.findAllWithFilters(status, clienteId, veiculoId, inicio, fim, page, tamanho)
                .stream().map(mapper::toResponse).toList();
        long total = osService.countAllWithFilters(status, clienteId, veiculoId, inicio, fim);
        return Response.ok(pagina(content, page, tamanho, total)).build();
    }

    @GET
    @Path("/tempo-medio")
    @RolesAllowed(RECEPCIONISTA)
    @Operation(summary = "Tempo médio de execução de OS (inclui o tempo pausado) com breakdown por mecânico")
    public Response getTempoMedio(
            @QueryParam("dataInicio") LocalDate dataInicio,
            @QueryParam("dataFim") LocalDate dataFim) {
        LocalDateTime inicio = dataInicio != null ? dataInicio.atStartOfDay() : null;
        LocalDateTime fim = dataFim != null ? dataFim.atTime(LocalTime.MAX) : null;
        var tempoMedio = osService.calcularTempoMedioExecucao(inicio, fim).orElse(null);
        var porMecanico = osService.calcularTempoMedioPorMecanico(inicio, fim);
        return Response.ok(new TempoMedioResponse(tempoMedio, porMecanico)).build();
    }

    @GET
    @Path("/{id}/status")
    @RolesAllowed({ RECEPCIONISTA, MECANICO, ALMOXARIFE, CLIENTE, SERVICO_EXECUTION })
    @Operation(summary = "Consultar status da OS (autenticado; o cliente só vê a própria OS)")
    public Response getStatus(@PathParam("id") UUID id) {
        OrdemDeServico os = osService.findById(id);
        garantirAcessoDoCliente(os);
        return Response.ok(mapper.toStatusResponse(os)).build();
    }

    @GET
    @Path("/{id}/detalhamento")
    @RolesAllowed({ RECEPCIONISTA, MECANICO, CLIENTE })
    @Operation(summary = "Detalhamento da OS: itens, orçamento, entrega e histórico de status")
    public Response detalhamento(@PathParam("id") UUID id) {
        var detalhe = osService.detalhar(id);
        garantirAcessoDoCliente(detalhe.os());
        return Response.ok(mapper.toDetalheResponse(detalhe)).build();
    }

    @GET
    @Path("/{id}")
    @RolesAllowed({ RECEPCIONISTA, MECANICO, CLIENTE })
    @Operation(summary = "Buscar OS por ID")
    public Response getById(@PathParam("id") UUID id) {
        OrdemDeServico os = osService.findById(id);
        garantirAcessoDoCliente(os);
        return Response.ok(mapper.toResponse(os)).build();
    }

    @PUT
    @Path("/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(RECEPCIONISTA)
    @Operation(summary = "Atualizar dados da OS (permitido apenas em RECEBIDA; 409 nos demais)")
    public Response update(@PathParam("id") UUID id, @NotNull @Valid CreateOrdemDeServicoRequest request) {
        OrdemDeServico os = osService.update(id, mapper.toCommand(request));
        return Response.ok(mapper.toResponse(os)).build();
    }

    @PUT
    @Path("/{id}/iniciar-diagnostico")
    @RolesAllowed({ MECANICO, SERVICO_EXECUTION })
    @Operation(summary = "Iniciar diagnóstico da OS")
    public Response iniciarDiagnostico(@PathParam("id") UUID id) {
        return Response.ok(mapper.toResponse(osService.iniciarDiagnostico(id))).build();
    }

    @PUT
    @Path("/{id}/finalizar-diagnostico")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed({ MECANICO, SERVICO_EXECUTION })
    @Operation(summary = "Finalizar diagnóstico e publicar evento para Orçamento")
    public Response finalizarDiagnostico(@PathParam("id") UUID id, @NotNull @Valid FinalizarDiagnosticoRequest request) {
        var command = new FinalizarDiagnosticoCommand(
                id, request.getDescricao(), mapper.toItemCommands(request.getItens()));
        return Response.ok(mapper.toResponse(osService.finalizarDiagnostico(command))).build();
    }

    @PUT
    @Path("/{id}/iniciar-execucao")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed({ MECANICO, SERVICO_EXECUTION })
    @Operation(summary = "Iniciar execução da OS")
    public Response iniciarExecucao(@PathParam("id") UUID id, @NotNull @Valid IniciarExecucaoRequest request) {
        var command = new IniciarExecucaoCommand(id, request.getMecanicoUuid(), request.getObservacao());
        return Response.ok(mapper.toResponse(osService.iniciarExecucao(command))).build();
    }

    @PUT
    @Path("/{id}/cancelar")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed({ RECEPCIONISTA, MECANICO })
    @Operation(summary = "Cancelar OS até Em execução (Finalizada, Entregue e Cancelada respondem 409; cliente não cancela)")
    public Response cancelar(@PathParam("id") UUID id, @NotNull @Valid MotivoRequest request) {
        return Response.ok(mapper.toResponse(osService.cancelar(new CancelarOSCommand(id, request.getMotivo()))))
                .build();
    }

    @PATCH
    @Path("/{id}/entregar")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(RECEPCIONISTA)
    @Operation(summary = "Registrar entrega do veículo (Finalizada com entrega liberada, ou Cancelada)")
    public Response entregar(@PathParam("id") UUID id, @NotNull @Valid RecebidoPorRequest request) {
        return Response.ok(mapper.toResponse(osService.entregar(new EntregarOSCommand(id, request.getRecebidoPor()))))
                .build();
    }

    /** O cliente consulta só a própria OS: compara o {@code sub} do token com o dono do recurso (403, ERR-071). */
    private void garantirAcessoDoCliente(OrdemDeServico os) {
        boolean somenteCliente = identity.getRoles().contains(CLIENTE) && identity.getRoles().size() == 1;
        if (somenteCliente && !os.getClienteUuid().toString().equals(identity.getPrincipal().getName())) {
            throw AppException.forbidden("Perfil sem permissão: a OS pertence a outro cliente");
        }
    }

    private static int limitarTamanho(int size) {
        return Math.min(Math.max(size, 1), 100);
    }

    private OrdemDeServicoPageResponse pagina(java.util.List<OrdemDeServicoResponse> content, int page, int size,
                                              long total) {
        int totalPages = (int) Math.ceil((double) total / size);
        return new OrdemDeServicoPageResponse(content, page, size, total, totalPages);
    }
}

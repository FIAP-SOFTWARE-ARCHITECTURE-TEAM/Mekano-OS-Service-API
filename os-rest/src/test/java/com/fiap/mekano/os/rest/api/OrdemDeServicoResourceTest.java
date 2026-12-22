package com.fiap.mekano.os.rest.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fiap.mekano.os.domain.model.TipoItemOs;
import com.fiap.mekano.os.rest.api.security.PerfisAdministradorAugmentor;
import com.fiap.mekano.os.domain.model.TipoOrcamento;
import com.fiap.mekano.os.domain.port.in.CreateOrdemDeServicoCommand;
import com.fiap.mekano.os.domain.port.in.DecisaoOrcamentoCommand;
import com.fiap.mekano.os.domain.port.in.EventoOsCommand;
import com.fiap.mekano.os.domain.port.in.ExecucaoFinalizadaCommand;
import com.fiap.mekano.os.domain.port.in.OrcamentoGeradoCommand;
import com.fiap.mekano.os.domain.port.in.OrdemDeServicoServicePort;
import com.fiap.mekano.os.domain.port.in.PagamentoConfirmadoCommand;
import com.fiap.mekano.os.domain.port.out.CatalogoQueryPort;
import com.fiap.mekano.os.domain.port.out.CatalogoQueryPort.CatalogoItemSnapshot;
import com.fiap.mekano.os.domain.port.out.ClienteQueryPort;
import com.fiap.mekano.os.domain.port.out.VeiculoQueryPort;
import com.fiap.mekano.os.domain.port.out.VeiculoQueryPort.VeiculoSnapshot;

import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;

@QuarkusTest
class OrdemDeServicoResourceTest {

    private static final UUID CLIENTE = UUID.randomUUID();
    private static final UUID VEICULO = UUID.randomUUID();
    private static final UUID PECA = UUID.randomUUID();
    private static final UUID MECANICO = UUID.randomUUID();
    private static final UUID ORCAMENTO = UUID.randomUUID();
    private static final String USUARIO = "00000000-0000-0000-0000-000000000010";

    @InjectMock
    ClienteQueryPort clienteQuery;

    @InjectMock
    VeiculoQueryPort veiculoQuery;

    @InjectMock
    CatalogoQueryPort catalogoQuery;

    @Inject
    OrdemDeServicoServicePort osService;

    @BeforeEach
    void setupMocks() {
        when(clienteQuery.existsActiveById(CLIENTE)).thenReturn(true);
        when(veiculoQuery.buscarAtivo(VEICULO)).thenReturn(Optional.of(new VeiculoSnapshot(VEICULO, CLIENTE, true)));
        when(catalogoQuery.buscarItem(PECA, TipoItemOs.PECA)).thenReturn(Optional.of(
                new CatalogoItemSnapshot(PECA, TipoItemOs.PECA, "Pastilha de freio", new BigDecimal("120.00"), true)));
    }

    private UUID criarOsNoServico() {
        return osService.create(new CreateOrdemDeServicoCommand(CLIENTE, VEICULO, "Revisão", List.of())).getId();
    }

    private String corpoCriacao(String descricao, int quantidade) {
        return """
                {
                  "clienteUuid": "%s",
                  "veiculoUuid": "%s",
                  "descricaoProblema": "%s",
                  "itens": [{"referenciaUuid": "%s", "tipo": "PECA", "quantidade": %d}]
                }
                """.formatted(CLIENTE, VEICULO, descricao, PECA, quantidade);
    }

    @Test
    @TestSecurity(user = USUARIO, roles = { "recepcionista", "mecanico" })
    void fluxoCompletoDoCicloDeVidaDaOsComHistoricoEEventos() {
        String osIdStr = given()
                .contentType(ContentType.JSON)
                .body(corpoCriacao("Barulho no freio", 2))
                .when().post("/api/v1/os")
                .then()
                .statusCode(201)
                .header("Location", notNullValue())
                .body("status", equalTo("RECEBIDA"))
                .body("valorTotalItens", equalTo(240.00f))
                .body("itens", hasSize(1))
                .extract().path("uuid");
        UUID osId = UUID.fromString(osIdStr);

        given().contentType(ContentType.JSON).body(corpoCriacao("Barulho no freio dianteiro", 1))
                .when().put("/api/v1/os/{id}", osId)
                .then().statusCode(200)
                .body("descricaoProblema", equalTo("Barulho no freio dianteiro"))
                .body("valorTotalItens", equalTo(120.00f));

        given().when().get("/api/v1/os").then().statusCode(200).body("content", notNullValue());
        given().queryParam("status", "RECEBIDA").when().get("/api/v1/os/filtro")
                .then().statusCode(200)
                .body("content", notNullValue())
                .body("totalElements", greaterThanOrEqualTo(1))
                .body("page", equalTo(0));
        given().when().get("/api/v1/os/{id}", osId).then().statusCode(200).body("uuid", equalTo(osIdStr));

        given().when().put("/api/v1/os/{id}/iniciar-diagnostico", osId)
                .then().statusCode(200).body("status", equalTo("EM_DIAGNOSTICO"));
        given().contentType(ContentType.JSON).body("{\"descricao\": \"Pastilha gasta\", \"itens\": []}")
                .when().put("/api/v1/os/{id}/finalizar-diagnostico", osId)
                .then().statusCode(200).body("status", equalTo("AGUARDANDO_APROVACAO"));

        // Saga: Billing gera e o cliente aprova o orçamento; a OS publica a reserva de peças.
        osService.registrarOrcamentoGerado(new OrcamentoGeradoCommand(
                UUID.randomUUID(), osId, ORCAMENTO, TipoOrcamento.INICIAL, null, null));
        osService.registrarOrcamentoAprovado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), osId, ORCAMENTO, TipoOrcamento.INICIAL, null));

        given().contentType(ContentType.JSON).body("{\"mecanicoUuid\": \"%s\", \"observacao\": \"Trocando\"}".formatted(MECANICO))
                .when().put("/api/v1/os/{id}/iniciar-execucao", osId)
                .then().statusCode(200).body("status", equalTo("EM_EXECUCAO"));

        // O Execution anuncia o fim; a OS finaliza e o endpoint de finalização manual não existe mais.
        osService.finalizarPorExecucao(new ExecucaoFinalizadaCommand(UUID.randomUUID(), osId, null, "Concluído"));
        given().contentType(ContentType.JSON).body("{\"observacao\": \"x\"}")
                .when().put("/api/v1/os/{id}/finalizar-execucao", osId)
                .then().statusCode(404);

        // Entrega antes da liberação: conflito (ADR-004, ERR-053).
        given().contentType(ContentType.JSON).body("{\"recebidoPor\": \"João\"}")
                .when().patch("/api/v1/os/{id}/entregar", osId)
                .then().statusCode(409).contentType("application/problem+json").body("status", equalTo(409));

        osService.aplicarPagamentoConfirmado(new PagamentoConfirmadoCommand(UUID.randomUUID(), osId, false));
        given().contentType(ContentType.JSON).body("{\"recebidoPor\": \"João\"}")
                .when().patch("/api/v1/os/{id}/entregar", osId).then().statusCode(409);

        osService.aplicarPagamentoConfirmado(new PagamentoConfirmadoCommand(UUID.randomUUID(), osId, true));
        given().contentType(ContentType.JSON).body("{\"recebidoPor\": \"João\"}")
                .when().patch("/api/v1/os/{id}/entregar", osId)
                .then().statusCode(200)
                .body("status", equalTo("ENTREGUE"))
                .body("statusEntrega", equalTo("ENTREGUE"));

        given().when().get("/api/v1/os/{id}/detalhamento", osId)
                .then().statusCode(200)
                .body("status", equalTo("ENTREGUE"))
                .body("itens", hasSize(1))
                .body("historico", hasSize(greaterThanOrEqualTo(7)))
                .body("historico[0].statusNovo", equalTo("RECEBIDA"))
                .body("historico[0].perfil", equalTo("RECEPCIONISTA"))
                .body("historico[0].usuarioId", equalTo(USUARIO))
                .body("historico.perfil", org.hamcrest.Matchers.hasItem("SISTEMA"))
                .body("historico[-1].statusNovo", equalTo("ENTREGUE"));

        given().when().get("/api/v1/os/tempo-medio").then().statusCode(200);
    }

    @Test
    @TestSecurity(user = USUARIO, roles = { "administrador" }, augmentors = PerfisAdministradorAugmentor.class)
    void administradorHerdaOsPerfisDeRecepcionistaEMecanico() {
        String id = given().contentType(ContentType.JSON).body(corpoCriacao("Alinhamento", 1))
                .when().post("/api/v1/os").then().statusCode(201).extract().path("uuid");

        given().when().put("/api/v1/os/{id}/iniciar-diagnostico", id).then().statusCode(200);
        given().when().get("/api/v1/os/tempo-medio").then().statusCode(200);
        given().when().get("/api/v1/os/{id}/detalhamento", id)
                .then().statusCode(200).body("historico[0].perfil", equalTo("ADMINISTRADOR"));
    }

    @Test
    @TestSecurity(user = USUARIO, roles = { "recepcionista" })
    void respostasSeguemOsNomesDoContratoComTimestampsUtc() {
        String utc = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z";
        String id = given().contentType(ContentType.JSON).body(corpoCriacao("Alinhamento", 1))
                .when().post("/api/v1/os").then().statusCode(201)
                .body("$", not(hasKey("id")))
                .body("$", not(hasKey("createdAt")))
                .body("criadoEm", matchesPattern(utc))
                .body("atualizadoEm", matchesPattern(utc))
                .body("itens[0].uuid", notNullValue())
                .extract().path("uuid");

        for (String caminho : List.of("/api/v1/os/{id}/status", "/api/v1/os/{id}/detalhamento")) {
            given().when().get(caminho, id).then().statusCode(200)
                    .body("uuid", equalTo(id))
                    .body("$", not(hasKey("id")))
                    .body("criadoEm", matchesPattern(utc))
                    .body("atualizadoEm", matchesPattern(utc));
        }
        given().when().get("/api/v1/os/{id}/detalhamento", id).then()
                .body("historico[0].ocorridoEm", matchesPattern(utc));
        given().queryParam("sort", "criadoEm,asc").when().get("/api/v1/os").then().statusCode(200);
    }

    @Test
    @TestSecurity(user = USUARIO, roles = { "recepcionista" })
    void errosDeValidacaoSaoProblemJsonComListaDeCampos() {
        // problem+json não declara charset: o RestAssured assumiria ISO-8859-1
        given().config(io.restassured.RestAssured.config().decoderConfig(
                        io.restassured.config.DecoderConfig.decoderConfig().defaultContentCharset("UTF-8")))
                .contentType(ContentType.JSON).body(corpoCriacao(" ", 0))
                .when().post("/api/v1/os")
                .then().statusCode(400)
                .contentType("application/problem+json")
                .body("status", equalTo(400))
                .body("errors.field", hasItems("descricaoProblema", "itens[0].quantidade"))
                .body("errors.message", hasItems("Descrição do problema é obrigatória",
                        "Quantidade deve ser maior que zero"));
    }

    @Test
    void semTokenTodosOsEndpointsExigemAutenticacao() {
        UUID id = criarOsNoServico();

        given().when().get("/api/v1/os/{id}/status", id).then().statusCode(401);
        given().when().get("/api/v1/os/{id}", id).then().statusCode(401);
        given().when().get("/api/v1/os/{id}/detalhamento", id).then().statusCode(401);
        given().when().get("/api/v1/os").then().statusCode(401);
        given().when().get("/api/v1/os/filtro").then().statusCode(401);
        given().contentType(ContentType.JSON).body(corpoCriacao("x", 1))
                .when().post("/api/v1/os").then().statusCode(401);
        given().when().get("/api/v1/internal/os/nao-encerradas?clienteUuid={c}", CLIENTE).then().statusCode(401);
    }

    @Test
    @TestSecurity(user = USUARIO, roles = { "recepcionista" })
    void recepcionistaCancelaAteEmExecucaoEEntregaAOsCanceladaSemPagamento() {
        String id = given().contentType(ContentType.JSON).body(corpoCriacao("Alinhamento", 1))
                .when().post("/api/v1/os").then().statusCode(201).extract().path("uuid");

        // Recepcionista não inicia diagnóstico (perfil mecânico) -> 403.
        given().when().put("/api/v1/os/{id}/iniciar-diagnostico", id).then().statusCode(403);

        given().contentType(ContentType.JSON).body("{\"motivo\": \"Cliente desistiu\"}")
                .when().put("/api/v1/os/{id}/cancelar", id)
                .then().statusCode(200)
                .body("status", equalTo("CANCELADA"))
                .body("statusEntrega", equalTo("NAO_LIBERADA"));

        // Cancelar de novo -> 409.
        given().contentType(ContentType.JSON).body("{\"motivo\": \"de novo\"}")
                .when().put("/api/v1/os/{id}/cancelar", id).then().statusCode(409);

        // RN-003: Cancelada pode virar Entregue.
        given().contentType(ContentType.JSON).body("{\"recebidoPor\": \"Cliente\"}")
                .when().patch("/api/v1/os/{id}/entregar", id)
                .then().statusCode(200)
                .body("status", equalTo("ENTREGUE"))
                .body("statusEntrega", equalTo("ENTREGUE"));

        given().when().get("/api/v1/os/{id}", UUID.randomUUID())
                .then().statusCode(404).contentType("application/problem+json");
    }

    @Test
    @TestSecurity(user = USUARIO, roles = { "recepcionista" })
    void cancelarOsFinalizadaRespondeConflito() {
        UUID id = osFinalizada();

        given().contentType(ContentType.JSON).body("{\"motivo\": \"tarde\"}")
                .when().put("/api/v1/os/{id}/cancelar", id)
                .then().statusCode(409).body("detail", org.hamcrest.Matchers.containsString("Finalizada"));
    }

    private UUID osFinalizada() {
        UUID id = osService.create(new CreateOrdemDeServicoCommand(CLIENTE, VEICULO, "Revisão",
                List.of(new com.fiap.mekano.os.domain.port.in.CreateItemOsCommand(PECA, TipoItemOs.PECA, 1L)))).getId();
        osService.iniciarDiagnostico(id);
        osService.finalizarDiagnostico(new com.fiap.mekano.os.domain.port.in.FinalizarDiagnosticoCommand(
                id, "ok", List.of()));
        osService.registrarOrcamentoAprovado(new DecisaoOrcamentoCommand(
                UUID.randomUUID(), id, ORCAMENTO, TipoOrcamento.INICIAL, null));
        osService.iniciarExecucao(new com.fiap.mekano.os.domain.port.in.IniciarExecucaoCommand(id, MECANICO, null));
        osService.finalizarPorExecucao(new ExecucaoFinalizadaCommand(UUID.randomUUID(), id, null, null));
        return id;
    }

    @Test
    @TestSecurity(user = USUARIO, roles = { "recepcionista" })
    void cobrancaFalhouVoltaAOsEEstornoBloqueiaAEntrega() {
        UUID id = osFinalizada();
        osService.aplicarPagamentoConfirmado(new PagamentoConfirmadoCommand(UUID.randomUUID(), id, true));
        osService.aplicarPagamentoEstornado(new EventoOsCommand(UUID.randomUUID(), id));

        given().contentType(ContentType.JSON).body("{\"recebidoPor\": \"x\"}")
                .when().patch("/api/v1/os/{id}/entregar", id).then().statusCode(409);

        osService.compensarCobrancaFalhou(new EventoOsCommand(UUID.randomUUID(), id));
        given().when().get("/api/v1/os/{id}", id).then().statusCode(200).body("status", equalTo("EM_EXECUCAO"));
    }

    @Test
    @TestSecurity(user = USUARIO, roles = { "recepcionista" })
    void validacaoDeCorpoRetorna400() {
        given().contentType(ContentType.JSON).body("{\"descricaoProblema\": \"sem cliente\"}")
                .when().post("/api/v1/os").then().statusCode(400);
    }

    @Test
    @TestSecurity(user = "11111111-1111-1111-1111-111111111111", roles = { "cliente" })
    void clienteConsultaApenasAPropriaOsEMecanicoAlmoxarifeNaoCriam() {
        UUID dono = UUID.randomUUID();
        UUID meuVeiculo = UUID.randomUUID();
        when(clienteQuery.existsActiveById(dono)).thenReturn(true);
        when(veiculoQuery.buscarAtivo(meuVeiculo)).thenReturn(Optional.of(new VeiculoSnapshot(meuVeiculo, dono, true)));
        UUID alheia = criarOsNoServico();
        UUID propria = osService.create(new CreateOrdemDeServicoCommand(dono, meuVeiculo, "Minha", List.of())).getId();

        // O token do cliente tem o UUID do cliente em sub; só a OS dele aparece.
        given().when().get("/api/v1/os/{id}/status", alheia).then().statusCode(403);
        given().when().get("/api/v1/os/{id}/detalhamento", alheia).then().statusCode(403);
        given().when().get("/api/v1/os/{id}", alheia).then().statusCode(403);
        // Cliente não cria nem lista (SECURITY §2.2).
        given().when().get("/api/v1/os").then().statusCode(403);
        given().contentType(ContentType.JSON).body(corpoCriacao("x", 1))
                .when().post("/api/v1/os").then().statusCode(403);
        // propria existe, mas o sub do teste é outro UUID: 403 também (sub != dono).
        given().when().get("/api/v1/os/{id}/status", propria).then().statusCode(403);
    }

    @Test
    @TestSecurity(user = "00000000-0000-0000-0000-0000000000aa", roles = { "cliente" })
    void clienteVeAPropriaOsPeloSubDoToken() {
        UUID dono = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
        UUID meuVeiculo = UUID.randomUUID();
        when(clienteQuery.existsActiveById(dono)).thenReturn(true);
        when(veiculoQuery.buscarAtivo(meuVeiculo)).thenReturn(Optional.of(new VeiculoSnapshot(meuVeiculo, dono, true)));
        UUID propria = osService.create(new CreateOrdemDeServicoCommand(dono, meuVeiculo, "Minha", List.of())).getId();

        given().when().get("/api/v1/os/{id}/status", propria).then().statusCode(200).body("status", equalTo("RECEBIDA"));
        given().when().get("/api/v1/os/{id}/detalhamento", propria).then().statusCode(200)
                .body("historico", hasSize(1));
        given().when().get("/api/v1/os/{id}", propria).then().statusCode(200);
    }

    @Test
    @TestSecurity(user = "svc-execution", roles = { "service:execution" })
    void tokenDeServicoDoExecutionIniciaDiagnosticoEConsultaStatus() {
        UUID id = criarOsNoServico();

        given().when().put("/api/v1/os/{id}/iniciar-diagnostico", id).then().statusCode(200);
        given().when().get("/api/v1/os/{id}/status", id).then().statusCode(200).body("status", equalTo("EM_DIAGNOSTICO"));
        given().when().get("/api/v1/os/{id}/detalhamento", id).then().statusCode(403);
    }

    // ───────────── /internal/os/nao-encerradas (RN-031, proposto) ─────────────

    @Test
    @TestSecurity(user = "svc-registry", roles = { "service:registry" })
    void registryConsultaOsNaoEncerradasPorClienteOuPeca() {
        UUID cliente = UUID.randomUUID();
        UUID veiculo = UUID.randomUUID();
        when(clienteQuery.existsActiveById(cliente)).thenReturn(true);
        when(veiculoQuery.buscarAtivo(veiculo)).thenReturn(Optional.of(new VeiculoSnapshot(veiculo, cliente, true)));
        UUID pecaDoCliente = UUID.randomUUID();
        when(catalogoQuery.buscarItem(pecaDoCliente, TipoItemOs.PECA)).thenReturn(Optional.of(
                new CatalogoItemSnapshot(pecaDoCliente, TipoItemOs.PECA, "Filtro", BigDecimal.TEN, true)));
        UUID aberta = osService.create(new CreateOrdemDeServicoCommand(cliente, veiculo, "Aberta",
                List.of(new com.fiap.mekano.os.domain.port.in.CreateItemOsCommand(pecaDoCliente, TipoItemOs.PECA, 1L))))
                .getId();

        given().queryParam("clienteUuid", cliente).when().get("/api/v1/internal/os/nao-encerradas")
                .then().statusCode(200).body("existe", equalTo(true)).body("total", equalTo(1));
        given().queryParam("pecaUuid", pecaDoCliente).when().get("/api/v1/internal/os/nao-encerradas")
                .then().statusCode(200).body("existe", equalTo(true));
        given().queryParam("clienteUuid", UUID.randomUUID()).when().get("/api/v1/internal/os/nao-encerradas")
                .then().statusCode(200).body("existe", equalTo(false)).body("total", equalTo(0));
        given().when().get("/api/v1/internal/os/nao-encerradas").then().statusCode(400);

        osService.cancelar(new com.fiap.mekano.os.domain.port.in.CancelarOSCommand(aberta, "x"));
        given().queryParam("clienteUuid", cliente).when().get("/api/v1/internal/os/nao-encerradas")
                .then().statusCode(200).body("existe", equalTo(false));
    }

    @Test
    @TestSecurity(user = USUARIO, roles = { "administrador", "recepcionista" })
    void rotaInternaRejeitaTokenDeUsuario() {
        given().queryParam("clienteUuid", CLIENTE).when().get("/api/v1/internal/os/nao-encerradas")
                .then().statusCode(403);
    }

    @Test
    @TestSecurity(user = USUARIO, roles = { "recepcionista" })
    void correlationIdEEcoadoOuGeradoNaResposta() {
        given().header("X-Correlation-Id", "abc-123").when().get("/api/v1/os/00000000-0000-0000-0000-000000000404")
                .then().statusCode(404).header("X-Correlation-Id", equalTo("abc-123"));
        given().when().get("/api/v1/os/00000000-0000-0000-0000-000000000404")
                .then().statusCode(404).header("X-Correlation-Id", notNullValue());
        given().header("X-Correlation-Id", "x".repeat(200)).when().get("/api/v1/os/00000000-0000-0000-0000-000000000404")
                .then().statusCode(404).header("X-Correlation-Id", org.hamcrest.Matchers.not(equalTo("x".repeat(200))));
    }
}

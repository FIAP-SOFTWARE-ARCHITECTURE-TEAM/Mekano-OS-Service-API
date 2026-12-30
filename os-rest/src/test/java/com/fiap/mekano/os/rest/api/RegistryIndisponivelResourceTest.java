package com.fiap.mekano.os.rest.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ValidatableResponse;
import io.smallrye.faulttolerance.api.CircuitBreakerMaintenance;
import jakarta.inject.Inject;

/** ERR-078: falha do Registry é 503; respostas de negócio (4xx) seguem como antes. */
@QuarkusTest
@QuarkusTestResource(value = DependenciaStub.class, restrictToAnnotatedClass = true)
@TestSecurity(user = "00000000-0000-0000-0000-000000000010", roles = "recepcionista")
class RegistryIndisponivelResourceTest {

    static final UUID CLIENTE_DO_VEICULO = UUID.randomUUID();

    @Inject
    CircuitBreakerMaintenance circuitBreakers;

    @BeforeEach
    void restaurar() {
        DependenciaStub.normal();
        circuitBreakers.resetAll();
    }

    /** UUIDs novos a cada chamada (exceto o dono do veículo) para não acertar o cache. */
    private ValidatableResponse criarOs(UUID cliente, String tipo) {
        String corpo = """
                {"clienteUuid": "%s", "veiculoUuid": "%s", "descricaoProblema": "Revisão",
                 "itens": [{"referenciaUuid": "%s", "tipo": "%s", "quantidade": 1}]}
                """.formatted(cliente, UUID.randomUUID(), UUID.randomUUID(), tipo);
        return given().contentType(ContentType.JSON).body(corpo).when().post("/api/v1/os").then();
    }

    private void esperaIndisponivel(ValidatableResponse resposta) {
        byte[] bytes = resposta.statusCode(503)
                .contentType("application/problem+json")
                .extract().asByteArray();
        // o corpo é UTF-8; o RestAssured assumiria ISO-8859-1 neste content type
        String corpo = new String(bytes, StandardCharsets.UTF_8);
        JsonPath problema = JsonPath.from(corpo);
        assertThat(problema.getMap("$")).containsOnlyKeys("type", "title", "status", "detail", "instance");
        assertThat(problema.getInt("status")).isEqualTo(503);
        assertThat(problema.getString("title")).isEqualTo("Service Unavailable");
        assertThat(problema.getString("detail"))
                .isEqualTo("Serviço dependente indisponível; operação não realizada");
        assertThat(corpo).doesNotContain("RestClient", "com.fiap", "127.0.0.1", "stacktrace");
    }

    @Test
    void registryRespondendoNormalmenteCriaAOs() {
        criarOs(CLIENTE_DO_VEICULO, "PECA").statusCode(201);
    }

    @ParameterizedTest
    @CsvSource({
            "clientes, 500, PECA", "clientes, 503, PECA", "clientes, -1, PECA", "clientes, -2, PECA",
            "veiculos, 500, PECA", "pecas, 502, PECA", "servicos, 504, SERVICO"
    })
    void falhaDoRegistryResponde503(String recurso, int status, String tipo) {
        DependenciaStub.registryRecurso = recurso;
        DependenciaStub.registryStatus = status;

        esperaIndisponivel(criarOs(CLIENTE_DO_VEICULO, tipo));
    }

    @Test
    void circuitoAbertoResponde503() {
        DependenciaStub.registryStatus = 500;
        esperaIndisponivel(criarOs(CLIENTE_DO_VEICULO, "PECA"));
        esperaIndisponivel(criarOs(CLIENTE_DO_VEICULO, "PECA"));

        DependenciaStub.registryStatus = 200;
        esperaIndisponivel(criarOs(UUID.randomUUID(), "PECA"));
    }

    @ParameterizedTest
    @CsvSource({ "500", "503", "401", "404", "-1", "-2" })
    void falhaAoObterTokenDeServicoResponde503(int status) {
        DependenciaStub.loginStatus = status;

        esperaIndisponivel(criarOs(CLIENTE_DO_VEICULO, "PECA"));
    }

    @ParameterizedTest
    @CsvSource({ "clientes, PECA", "veiculos, PECA", "pecas, PECA", "servicos, SERVICO" })
    void inexistenteNoRegistryContinua404(String recurso, String tipo) {
        DependenciaStub.registryRecurso = recurso;
        DependenciaStub.registryStatus = 404;
        // o dono do veículo já pode estar em cache como ativo
        UUID cliente = recurso.equals("clientes") ? UUID.randomUUID() : CLIENTE_DO_VEICULO;

        criarOs(cliente, tipo).statusCode(404).body("status", equalTo(404));
    }

    @ParameterizedTest
    @CsvSource({ "401", "403" })
    void recusaDoTokenDeServicoResponde503(int status) {
        DependenciaStub.registryStatus = status;

        esperaIndisponivel(criarOs(CLIENTE_DO_VEICULO, "PECA"));
    }

    @ParameterizedTest
    @CsvSource({
            "400, Bad Request, Dados de entrada inválidos",
            "409, Conflict, Operação recusada pelo estado atual do recurso",
            "422, Unprocessable Entity, Requisição recusada"
    })
    void demais4xxDoRegistryMantemOStatusSemDetalheInterno(int status, String titulo, String detalhe) {
        DependenciaStub.registryStatus = status;

        byte[] bytes = criarOs(CLIENTE_DO_VEICULO, "PECA").statusCode(status)
                .contentType("application/problem+json")
                .extract().asByteArray();
        String corpo = new String(bytes, StandardCharsets.UTF_8);
        JsonPath problema = JsonPath.from(corpo);
        assertThat(problema.getMap("$")).containsOnlyKeys("type", "title", "status", "detail", "instance");
        if (status != 422) {
            assertThat(problema.getString("title")).isEqualTo(titulo);
        }
        assertThat(problema.getString("detail")).isEqualTo(detalhe);
        assertThat(corpo).doesNotContain("RestClient", "com.fiap", "127.0.0.1", "stacktrace");
    }
}

package com.fiap.mekano.os.rest.api.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import jakarta.ws.rs.WebApplicationException;

/** A mensagem da exceção JAX-RS (nomes de classe e método do REST client) nunca vai para o corpo. */
class ApiExceptionMapperTest {

    @ParameterizedTest
    @CsvSource({
            "400, Dados de entrada inválidos",
            "401, Token ausente ou inválido",
            "403, Perfil sem permissão para este endpoint",
            "404, Recurso não encontrado",
            "405, Requisição recusada",
            "409, Operação recusada pelo estado atual do recurso",
            "429, Requisição recusada",
            "500, Erro interno do servidor",
            "502, Erro interno do servidor"
    })
    void webApplicationExceptionUsaMensagemPorStatus(int status, String detalhe) {
        var causa = new WebApplicationException(
                "Received from RegistryApiRestClient#getCliente", status);

        var resposta = new ApiExceptionMapper().toResponse(causa);

        assertThat(resposta.getStatus()).isEqualTo(status);
        assertThat(((ProblemDetail) resposta.getEntity()).detail()).isEqualTo(detalhe);
    }
}

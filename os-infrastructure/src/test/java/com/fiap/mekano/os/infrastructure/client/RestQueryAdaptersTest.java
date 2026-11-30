package com.fiap.mekano.os.infrastructure.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.fiap.mekano.os.domain.exception.AppException;
import com.fiap.mekano.os.domain.model.TipoItemOs;
import com.fiap.mekano.os.infrastructure.client.dto.ClienteClientResponse;
import com.fiap.mekano.os.infrastructure.client.dto.MovimentarEstoqueClientRequest;
import com.fiap.mekano.os.infrastructure.client.dto.PecaClientResponse;
import com.fiap.mekano.os.infrastructure.client.dto.ServicoClientResponse;
import com.fiap.mekano.os.infrastructure.client.dto.VeiculoClientResponse;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.Response;

@ExtendWith(MockitoExtension.class)
class RestQueryAdaptersTest {

    private static final UUID CLIENTE = UUID.randomUUID();
    private static final UUID VEICULO = UUID.randomUUID();
    private static final UUID PECA = UUID.randomUUID();
    private static final UUID SERVICO = UUID.randomUUID();
    private static final UUID OS = UUID.randomUUID();

    @Mock
    RegistryApiRestClient client;

    @Mock
    SuppliesApiRestClient suppliesClient;

    @Test
    void authorizationHeaderFactoryPropagaBearer() {
        var factory = new AuthorizationHeaderFactory();
        var incoming = new MultivaluedHashMap<String, String>();
        incoming.putSingle(HttpHeaders.AUTHORIZATION, "Bearer token-123");

        var out = factory.update(incoming, new MultivaluedHashMap<>());
        assertThat(out.getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer token-123");
        assertThat(factory.update(null, new MultivaluedHashMap<>())).isEmpty();
    }

    @Test
    void clienteAdapterRetornaAtivoOuFalseEm404() {
        var adapter = new ClienteQueryRestAdapter(client);

        when(client.getCliente(CLIENTE)).thenReturn(new ClienteClientResponse(CLIENTE, true));
        assertThat(adapter.existsActiveById(CLIENTE)).isTrue();

        when(client.getCliente(CLIENTE)).thenReturn(new ClienteClientResponse(CLIENTE, false));
        assertThat(adapter.existsActiveById(CLIENTE)).isFalse();

        doThrow(new WebApplicationException(404)).when(client).getCliente(CLIENTE);
        assertThat(adapter.existsActiveById(CLIENTE)).isFalse();

        doThrow(new WebApplicationException(500)).when(client).getCliente(CLIENTE);
        assertThatThrownBy(() -> adapter.existsActiveById(CLIENTE)).isInstanceOf(WebApplicationException.class);
    }

    @Test
    void veiculoAdapterValidaAtivoEDono() {
        var adapter = new VeiculoQueryRestAdapter(client);

        when(client.getVeiculo(VEICULO)).thenReturn(new VeiculoClientResponse(VEICULO, CLIENTE, true));
        assertThat(adapter.existsActiveByIdAndCliente(VEICULO, CLIENTE)).isTrue();
        assertThat(adapter.existsActiveByIdAndCliente(VEICULO, UUID.randomUUID())).isFalse();

        when(client.getVeiculo(VEICULO)).thenReturn(new VeiculoClientResponse(VEICULO, CLIENTE, false));
        assertThat(adapter.existsActiveByIdAndCliente(VEICULO, CLIENTE)).isFalse();

        when(client.getVeiculo(VEICULO)).thenThrow(new WebApplicationException(404));
        assertThat(adapter.existsActiveByIdAndCliente(VEICULO, CLIENTE)).isFalse();
    }

    @Test
    void catalogoAdapterMapeiaPecaEServicoETrata404() {
        var adapter = new CatalogoQueryRestAdapter(client);

        assertThat(adapter.buscarItem(null, TipoItemOs.PECA)).isEmpty();
        assertThat(adapter.buscarItem(PECA, null)).isEmpty();

        doReturn(new PecaClientResponse(PECA, "Filtro", new BigDecimal("35.00"), true)).when(client).getPeca(PECA);
        var peca = adapter.buscarItem(PECA, TipoItemOs.PECA).orElseThrow();
        assertThat(peca.referenciaUuid()).isEqualTo(PECA);
        assertThat(peca.descricao()).isEqualTo("Filtro");
        assertThat(peca.valorUnitario()).isEqualByComparingTo("35.00");
        assertThat(peca.ativo()).isTrue();

        doReturn(new ServicoClientResponse(SERVICO, "Troca de óleo", "Completa", new BigDecimal("90.00"), true))
                .when(client).getServico(SERVICO);
        var servico = adapter.buscarItem(SERVICO, TipoItemOs.SERVICO).orElseThrow();
        assertThat(servico.referenciaUuid()).isEqualTo(SERVICO);
        assertThat(servico.descricao()).isEqualTo("Troca de óleo");
        assertThat(servico.valorUnitario()).isEqualByComparingTo("90.00");

        doThrow(new WebApplicationException(404)).when(client).getPeca(PECA);
        assertThat(adapter.buscarItem(PECA, TipoItemOs.PECA)).isEmpty();

        doThrow(new WebApplicationException(404)).when(client).getServico(SERVICO);
        assertThat(adapter.buscarItem(SERVICO, TipoItemOs.SERVICO)).isEmpty();
    }

    @Test
    void suppliesAdapterEnviaMovimentosEConverte409EmAppException() {
        var adapter = new SuppliesEstoqueRestAdapter(suppliesClient);
        when(suppliesClient.movimentar(any())).thenReturn(Response.status(201).build());

        adapter.reservarPeca(OS, PECA, 2L);
        adapter.consumirPeca(OS, PECA, 2L);
        adapter.liberarReservaPeca(OS, PECA, 2L);

        ArgumentCaptor<MovimentarEstoqueClientRequest> captor =
                ArgumentCaptor.forClass(MovimentarEstoqueClientRequest.class);
        verify(suppliesClient, org.mockito.Mockito.times(3)).movimentar(captor.capture());
        assertThat(captor.getAllValues()).extracting(MovimentarEstoqueClientRequest::tipo)
                .containsExactly("RESERVA", "CONSUMO", "LIBERACAO");
        assertThat(captor.getAllValues().get(0).origem()).isEqualTo("EXTERNO");
        assertThat(captor.getAllValues().get(0).idempotencyKey()).isEqualTo("os:" + OS + ":reserva:" + PECA);

        doThrow(new WebApplicationException(409)).when(suppliesClient).movimentar(any());
        assertThatThrownBy(() -> adapter.reservarPeca(OS, PECA, 5L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getStatus()).isEqualTo(409);
    }
}

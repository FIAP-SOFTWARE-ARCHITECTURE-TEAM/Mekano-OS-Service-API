package com.fiap.mekano.os.domain.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import com.fiap.mekano.os.domain.exception.AppException;
import com.fiap.mekano.os.domain.exception.Messages;

import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.ToString;

/**
 * Item (peça ou serviço) de uma Ordem de Serviço.
 *
 * <p>Guarda um <b>snapshot</b> da descrição e do valor unitário no momento da criação:
 * mudanças posteriores no catálogo não afetam a OS. {@code referenciaUuid} aponta para a peça ou
 * serviço de origem (sem FK cross-contexto).
 *
 * <p>Itens de adendo (RN-020) guardam {@code orcamentoOrigemUuid} (o adendo do Billing) e ficam
 * <b>fora do escopo</b> ({@code noEscopo = false}) até a aprovação; a recusa, a expiração ou a
 * devolução a pendente (RN-043) os retiram do escopo pela mesma referência.
 */
@Getter
@Builder(access = AccessLevel.PRIVATE, toBuilder = true)
@ToString
public class ItemOs {

    private final UUID id;
    private final UUID referenciaUuid;
    private final TipoItemOs tipo;
    private final String descricao;
    private final BigDecimal valorUnitario;
    private final Long quantidade;
    private final LocalDateTime createdAt;
    private final UUID orcamentoOrigemUuid;
    private final boolean noEscopo;

    /** Cria um item novo, validando e normalizando os dados. */
    public static ItemOs create(UUID referenciaUuid, TipoItemOs tipo, String descricao,
                                BigDecimal valorUnitario, Long quantidade) {
        validar(referenciaUuid, tipo, descricao, valorUnitario, quantidade);
        return ItemOs.builder()
                .id(UUID.randomUUID())
                .referenciaUuid(referenciaUuid)
                .tipo(tipo)
                .descricao(descricao.strip())
                .valorUnitario(valorUnitario)
                .quantidade(quantidade)
                .createdAt(LocalDateTime.now(ZoneOffset.UTC))
                .noEscopo(true)
                .build();
    }

    /** Cria um item vindo de um adendo (fora do escopo até a aprovação do adendo). */
    public static ItemOs paraAdendo(UUID adendoUuid, UUID referenciaUuid, TipoItemOs tipo, String descricao,
                                    BigDecimal valorUnitario, Long quantidade) {
        if (adendoUuid == null) {
            throw AppException.badRequest(Messages.get("os.orcamento.required"));
        }
        validar(referenciaUuid, tipo, descricao, valorUnitario, quantidade);
        return ItemOs.builder()
                .id(UUID.randomUUID())
                .referenciaUuid(referenciaUuid)
                .tipo(tipo)
                .descricao(descricao.strip())
                .valorUnitario(valorUnitario)
                .quantidade(quantidade)
                .createdAt(LocalDateTime.now(ZoneOffset.UTC))
                .orcamentoOrigemUuid(adendoUuid)
                .noEscopo(false)
                .build();
    }

    /** Reconstrói um item a partir de dados persistidos (não gera UUID nem timestamp). */
    public static ItemOs reconstitute(UUID id, UUID referenciaUuid, TipoItemOs tipo, String descricao,
                                      BigDecimal valorUnitario, Long quantidade, LocalDateTime createdAt) {
        return reconstitute(id, referenciaUuid, tipo, descricao, valorUnitario, quantidade, createdAt, null, true);
    }

    /** Reconstrói um item persistido, com origem do orçamento e situação no escopo. */
    @SuppressWarnings("java:S107")
    public static ItemOs reconstitute(UUID id, UUID referenciaUuid, TipoItemOs tipo, String descricao,
                                      BigDecimal valorUnitario, Long quantidade, LocalDateTime createdAt,
                                      UUID orcamentoOrigemUuid, boolean noEscopo) {
        validar(referenciaUuid, tipo, descricao, valorUnitario, quantidade);
        return ItemOs.builder()
                .id(id)
                .referenciaUuid(referenciaUuid)
                .tipo(tipo)
                .descricao(descricao)
                .valorUnitario(valorUnitario)
                .quantidade(quantidade)
                .createdAt(createdAt)
                .orcamentoOrigemUuid(orcamentoOrigemUuid)
                .noEscopo(noEscopo)
                .build();
    }

    /** Cópia do item com a situação no escopo alterada. */
    public ItemOs comNoEscopo(boolean valor) {
        return toBuilder().noEscopo(valor).build();
    }

    public boolean isPeca() {
        return tipo == TipoItemOs.PECA;
    }

    public boolean isServico() {
        return tipo == TipoItemOs.SERVICO;
    }

    /** {@code true} se o item veio do orçamento/adendo informado. */
    public boolean veioDe(UUID orcamentoUuid) {
        return orcamentoUuid != null && orcamentoUuid.equals(orcamentoOrigemUuid);
    }

    /** Valor total do item (valor unitário × quantidade). */
    public BigDecimal getValorTotal() {
        return valorUnitario.multiply(BigDecimal.valueOf(quantidade));
    }

    private static void validar(UUID referenciaUuid, TipoItemOs tipo, String descricao,
                                BigDecimal valorUnitario, Long quantidade) {
        if (referenciaUuid == null) {
            throw AppException.badRequest(Messages.get("itemos.referencia.required"));
        }
        if (tipo == null) {
            throw AppException.badRequest(Messages.get("itemos.tipo.required"));
        }
        if (descricao == null || descricao.isBlank()) {
            throw AppException.badRequest(Messages.get("itemos.descricao.required"));
        }
        if (valorUnitario == null || valorUnitario.signum() <= 0) {
            throw AppException.badRequest(Messages.get("itemos.valor.invalido"));
        }
        if (quantidade == null || quantidade <= 0) {
            throw AppException.badRequest(Messages.get("itemos.quantidade.invalida"));
        }
    }
}

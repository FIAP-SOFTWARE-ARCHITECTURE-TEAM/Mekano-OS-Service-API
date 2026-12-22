package com.fiap.mekano.os.domain.model;

/** Tipo do orçamento no Billing: o inicial (do diagnóstico) ou um adendo pedido durante a execução. */
public enum TipoOrcamento {
    INICIAL,
    ADENDO;

    /** Interpreta o texto do evento; ausente ou desconhecido vale {@link #INICIAL}. */
    public static TipoOrcamento de(String valor) {
        if (valor == null || valor.isBlank()) {
            return INICIAL;
        }
        return valueOf(valor.strip().toUpperCase());
    }
}

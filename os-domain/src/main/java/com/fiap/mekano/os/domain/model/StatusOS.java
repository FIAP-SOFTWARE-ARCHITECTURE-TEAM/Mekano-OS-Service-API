package com.fiap.mekano.os.domain.model;

import java.util.Map;
import java.util.Set;

/**
 * Máquina de estados da Ordem de Serviço.
 *
 * <p>{@link #TRANSICOES} é a fonte única da verdade para transições válidas (alvo da spec):
 * <ul>
 *   <li>cancelamento permitido de qualquer estado até {@code EM_EXECUCAO} (RN-001); {@code FINALIZADA}
 *       nunca vai a {@code CANCELADA} (RN-002);</li>
 *   <li>{@code CANCELADA → ENTREGUE} (RN-003, devolução do veículo);</li>
 *   <li>compensações por evento: {@code FINALIZADA → EM_EXECUCAO} (RN-014, falha de cobrança) e
 *       {@code AGUARDANDO_EXECUCAO → AGUARDANDO_APROVACAO} (RN-043, reserva recusada).</li>
 * </ul>
 * Só {@code ENTREGUE} é terminal; {@code ENTREGUE} e {@code CANCELADA} são "encerradas" (RN-031).
 */
public enum StatusOS {

    RECEBIDA,
    EM_DIAGNOSTICO,
    AGUARDANDO_APROVACAO,
    AGUARDANDO_EXECUCAO,
    EM_EXECUCAO,
    FINALIZADA,
    ENTREGUE,
    CANCELADA;

    private static final Map<StatusOS, Set<StatusOS>> TRANSICOES = Map.of(
            RECEBIDA, Set.of(EM_DIAGNOSTICO, CANCELADA),
            EM_DIAGNOSTICO, Set.of(AGUARDANDO_APROVACAO, CANCELADA),
            AGUARDANDO_APROVACAO, Set.of(AGUARDANDO_EXECUCAO, CANCELADA),
            AGUARDANDO_EXECUCAO, Set.of(EM_EXECUCAO, CANCELADA, AGUARDANDO_APROVACAO),
            EM_EXECUCAO, Set.of(FINALIZADA, CANCELADA),
            FINALIZADA, Set.of(ENTREGUE, EM_EXECUCAO),
            ENTREGUE, Set.of(),
            CANCELADA, Set.of(ENTREGUE)
    );

    public boolean podeTransicionarPara(StatusOS destino) {
        return TRANSICOES.getOrDefault(this, Set.of()).contains(destino);
    }

    /** Sem saída: só {@code ENTREGUE} (a {@code CANCELADA} ainda pode ser entregue, RN-003). */
    public boolean isTerminal() {
        return TRANSICOES.getOrDefault(this, Set.of()).isEmpty();
    }

    /** OS encerrada para a regra de exclusão do Registry (RN-031): {@code ENTREGUE} ou {@code CANCELADA}. */
    public boolean isEncerrada() {
        return this == ENTREGUE || this == CANCELADA;
    }
}

package com.fiap.mekano.os.domain.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import com.fiap.mekano.os.domain.exception.AppException;
import com.fiap.mekano.os.domain.exception.Messages;

import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.ToString;

/**
 * Aggregate root do contexto de Ordem de Serviço.
 *
 * <p>Ciclo de vida: {@code RECEBIDA → EM_DIAGNOSTICO → AGUARDANDO_APROVACAO →
 * AGUARDANDO_EXECUCAO → EM_EXECUCAO → FINALIZADA → ENTREGUE}. O cancelamento vale até
 * {@code EM_EXECUCAO} (RN-001); {@code FINALIZADA} não cancela (RN-002); {@code CANCELADA} pode
 * virar {@code ENTREGUE} (RN-003). Transições ocorrem apenas por métodos explícitos (nunca
 * {@code setStatus}); transição inválida é conflito de estado (409, ADR-004).
 *
 * <p>Orçamento e Pagamento pertencem a outros serviços: a OS guarda a referência
 * {@code orcamentoUuid} e reage aos eventos deles (aprovação, pagamento, estorno).
 *
 * <p>Criação via {@link #create}; reconstrução a partir do banco via {@link #reconstitute}.
 */
@Getter
@Builder(access = AccessLevel.PRIVATE)
@ToString
public class OrdemDeServico {

    private final UUID id;
    private UUID clienteUuid;
    private UUID veiculoUuid;
    private String descricaoProblema;
    private StatusOS status;
    private StatusEntrega statusEntrega;
    private String motivoCancelamento;
    private UUID orcamentoUuid;
    private LocalDateTime dataAprovacao;
    private UUID mecanicoUuid;
    private LocalDateTime execucaoIniciadaEm;
    private LocalDateTime execucaoFinalizadaEm;
    private String observacaoExecucao;
    private LocalDateTime entregueEm;
    private String recebidoPor;
    private final LocalDateTime createdAt;
    private final LocalDateTime updatedAt;
    private final Long version;
    @Getter(AccessLevel.NONE)
    private List<ItemOs> itens;

    /** Cria uma nova OS com status {@code RECEBIDA}. */
    public static OrdemDeServico create(UUID clienteUuid, UUID veiculoUuid, String descricaoProblema) {
        validarDados(clienteUuid, veiculoUuid, descricaoProblema);
        return OrdemDeServico.builder()
                .id(UUID.randomUUID())
                .clienteUuid(clienteUuid)
                .veiculoUuid(veiculoUuid)
                .descricaoProblema(descricaoProblema.strip())
                .status(StatusOS.RECEBIDA)
                .statusEntrega(StatusEntrega.NAO_LIBERADA)
                .createdAt(LocalDateTime.now(ZoneOffset.UTC))
                .version(0L)
                .itens(new ArrayList<>())
                .build();
    }

    /** Reconstrói a OS a partir de dados persistidos (não gera UUID nem timestamp). */
    @SuppressWarnings("java:S107")
    public static OrdemDeServico reconstitute(UUID id, UUID clienteUuid, UUID veiculoUuid,
                                              String descricaoProblema, StatusOS status,
                                              StatusEntrega statusEntrega, String motivoCancelamento,
                                              UUID orcamentoUuid, LocalDateTime dataAprovacao,
                                              UUID mecanicoUuid, LocalDateTime execucaoIniciadaEm,
                                              LocalDateTime execucaoFinalizadaEm, String observacaoExecucao,
                                              LocalDateTime entregueEm, String recebidoPor,
                                              LocalDateTime createdAt, Long version, List<ItemOs> itens) {
        return reconstitute(id, clienteUuid, veiculoUuid, descricaoProblema, status, statusEntrega,
                motivoCancelamento, orcamentoUuid, dataAprovacao, mecanicoUuid, execucaoIniciadaEm,
                execucaoFinalizadaEm, observacaoExecucao, entregueEm, recebidoPor, createdAt, version, itens, null);
    }

    /** Como o anterior, com a data da última alteração ({@code null} se nunca alterada). */
    @SuppressWarnings("java:S107")
    public static OrdemDeServico reconstitute(UUID id, UUID clienteUuid, UUID veiculoUuid,
                                              String descricaoProblema, StatusOS status,
                                              StatusEntrega statusEntrega, String motivoCancelamento,
                                              UUID orcamentoUuid, LocalDateTime dataAprovacao,
                                              UUID mecanicoUuid, LocalDateTime execucaoIniciadaEm,
                                              LocalDateTime execucaoFinalizadaEm, String observacaoExecucao,
                                              LocalDateTime entregueEm, String recebidoPor,
                                              LocalDateTime createdAt, Long version, List<ItemOs> itens,
                                              LocalDateTime updatedAt) {
        return OrdemDeServico.builder()
                .id(id)
                .clienteUuid(clienteUuid)
                .veiculoUuid(veiculoUuid)
                .descricaoProblema(descricaoProblema)
                .status(status)
                .statusEntrega(statusEntrega == null ? StatusEntrega.NAO_LIBERADA : statusEntrega)
                .motivoCancelamento(motivoCancelamento)
                .orcamentoUuid(orcamentoUuid)
                .dataAprovacao(dataAprovacao)
                .mecanicoUuid(mecanicoUuid)
                .execucaoIniciadaEm(execucaoIniciadaEm)
                .execucaoFinalizadaEm(execucaoFinalizadaEm)
                .observacaoExecucao(observacaoExecucao)
                .entregueEm(entregueEm)
                .recebidoPor(recebidoPor)
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .version(version)
                .itens(itens == null ? new ArrayList<>() : new ArrayList<>(itens))
                .build();
    }

    /** Retorna uma cópia isolada da OS para evitar mutação compartilhada (ex.: objetos em cache). */
    public OrdemDeServico copy() {
        return reconstitute(
                id, clienteUuid, veiculoUuid, descricaoProblema, status, statusEntrega,
                motivoCancelamento, orcamentoUuid, dataAprovacao, mecanicoUuid,
                execucaoIniciadaEm, execucaoFinalizadaEm, observacaoExecucao,
                entregueEm, recebidoPor, createdAt, version, itens, updatedAt);
    }

    // ───────────── Dados cadastrais e itens ─────────────

    /** Atualiza os dados cadastrais. Permitido apenas em {@code RECEBIDA} (409 nos demais, ERR-054). */
    public void atualizar(UUID clienteUuid, UUID veiculoUuid, String descricaoProblema) {
        if (status != StatusOS.RECEBIDA) {
            throw AppException.conflict(Messages.get("os.dados.so.recebida", status));
        }
        validarDados(clienteUuid, veiculoUuid, descricaoProblema);
        this.clienteUuid = clienteUuid;
        this.veiculoUuid = veiculoUuid;
        this.descricaoProblema = descricaoProblema.strip();
    }

    /** Adiciona um item (snapshot). Permitido em {@code RECEBIDA} e {@code EM_DIAGNOSTICO}. */
    public void adicionarItem(ItemOs item) {
        garantirItensEditaveis();
        if (item == null) {
            throw AppException.badRequest(Messages.get("os.item.required"));
        }
        itens.add(item);
    }

    /** Substitui todos os itens. Permitido em {@code RECEBIDA} e {@code EM_DIAGNOSTICO}. */
    public void substituirItens(List<ItemOs> novosItens) {
        garantirItensEditaveis();
        List<ItemOs> copia = novosItens == null ? new ArrayList<>() : new ArrayList<>(novosItens);
        if (copia.stream().anyMatch(i -> i == null)) {
            throw AppException.badRequest(Messages.get("os.item.required"));
        }
        this.itens = copia;
    }

    /** Itens <b>no escopo</b> da OS (visão somente leitura); exclui os de adendo ainda não aprovado. */
    public List<ItemOs> getItens() {
        return itens.stream().filter(ItemOs::isNoEscopo).toList();
    }

    /** Todos os itens, inclusive os de adendo fora do escopo (uso da persistência). */
    public List<ItemOs> getTodosItens() {
        return Collections.unmodifiableList(itens);
    }

    /** Soma dos valores dos itens no escopo (snapshot). */
    public BigDecimal getValorTotalItens() {
        return getItens().stream().map(ItemOs::getValorTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    // ───────────── Transições do ciclo de vida ─────────────

    /** {@code RECEBIDA → EM_DIAGNOSTICO}. */
    public void iniciarDiagnostico() {
        transicionar(StatusOS.EM_DIAGNOSTICO);
    }

    /** {@code EM_DIAGNOSTICO → AGUARDANDO_APROVACAO}. Exige ao menos um item. */
    public void finalizarDiagnostico() {
        if (status == StatusOS.EM_DIAGNOSTICO && getItens().isEmpty()) {
            throw AppException.unprocessable(Messages.get("os.itens.sem.itens"));
        }
        transicionar(StatusOS.AGUARDANDO_APROVACAO);
    }

    /**
     * Liga o orçamento inicial (ou o refeito, que substitui o anterior) à OS ao consumir
     * {@code OrcamentoGerado} (RN-012, RN-043). Não muda o status.
     */
    public void registrarOrcamentoGerado(UUID orcamentoUuid) {
        if (orcamentoUuid == null) {
            throw AppException.badRequest(Messages.get("os.orcamento.required"));
        }
        this.orcamentoUuid = orcamentoUuid;
    }

    /**
     * {@code AGUARDANDO_APROVACAO → AGUARDANDO_EXECUCAO}. Chamado ao consumir o evento
     * de orçamento inicial aprovado (inclusive a reaprovação, RN-043).
     */
    public void registrarAprovacaoOrcamento(UUID orcamentoUuid) {
        if (orcamentoUuid == null) {
            throw AppException.badRequest(Messages.get("os.orcamento.required"));
        }
        transicionar(StatusOS.AGUARDANDO_EXECUCAO);
        this.orcamentoUuid = orcamentoUuid;
        this.dataAprovacao = LocalDateTime.now(ZoneOffset.UTC);
    }

    /** {@code AGUARDANDO_EXECUCAO → EM_EXECUCAO}. */
    public void iniciarExecucao(UUID mecanicoUuid, String observacao) {
        if (mecanicoUuid == null) {
            throw AppException.badRequest(Messages.get("os.mecanico.required"));
        }
        transicionar(StatusOS.EM_EXECUCAO);
        this.mecanicoUuid = mecanicoUuid;
        this.execucaoIniciadaEm = LocalDateTime.now(ZoneOffset.UTC);
        this.observacaoExecucao = normalizar(observacao);
    }

    /**
     * {@code EM_EXECUCAO → FINALIZADA}, ao consumir {@code ExecucaoFinalizada} (RN-007). O instante da
     * finalização é o informado pelo Execution (ou agora, se ausente).
     */
    public void finalizarExecucao(LocalDateTime finalizadaEm, String observacao) {
        transicionar(StatusOS.FINALIZADA);
        this.execucaoFinalizadaEm = finalizadaEm != null ? finalizadaEm : LocalDateTime.now(ZoneOffset.UTC);
        String obs = normalizar(observacao);
        if (obs != null) {
            this.observacaoExecucao = obs;
        }
    }

    /**
     * Cancela a OS em qualquer status até {@code EM_EXECUCAO} (RN-001). {@code FINALIZADA} responde
     * conflito com a mensagem do ERR-051 (RN-002); {@code ENTREGUE} e {@code CANCELADA}, ERR-052. Usado
     * no cancelamento manual e em orçamento reprovado ou expirado. Não altera a situação da entrega.
     */
    public void cancelar(String motivo) {
        if (motivo == null || motivo.isBlank()) {
            throw AppException.badRequest(Messages.get("os.cancelamento.motivo.required"));
        }
        if (status == StatusOS.FINALIZADA) {
            throw AppException.conflict(Messages.get("os.finalizada.nao.cancela"));
        }
        transicionar(StatusOS.CANCELADA);
        this.motivoCancelamento = motivo.strip();
    }

    /**
     * Aplica o pagamento confirmado: a OS só <b>aplica</b> o {@code entregaLiberada} informado pelo
     * Billing (RN-022, RN-059), sem consultá-lo e sem avançar o status da OS. Não altera OS já entregue.
     */
    public void aplicarPagamentoConfirmado(boolean entregaLiberada) {
        if (statusEntrega == StatusEntrega.ENTREGUE) {
            return;
        }
        this.statusEntrega = entregaLiberada ? StatusEntrega.LIBERADA_PARA_ENTREGA : StatusEntrega.NAO_LIBERADA;
    }

    /** Estorno do pagamento: volta a bloquear a entrega se o veículo ainda não foi entregue (RN-026). */
    public void aplicarPagamentoEstornado() {
        if (statusEntrega == StatusEntrega.LIBERADA_PARA_ENTREGA) {
            this.statusEntrega = StatusEntrega.NAO_LIBERADA;
        }
    }

    /**
     * Registra a entrega do veículo. {@code FINALIZADA → ENTREGUE} exige a entrega liberada (senão 409,
     * ERR-053). {@code CANCELADA → ENTREGUE} é permitida mesmo com a entrega {@code NAO_LIBERADA}
     * (RN-003, CR-005). Os demais status respondem 409 (ERR-052).
     */
    public void entregar(String recebidoPor) {
        if (recebidoPor == null || recebidoPor.isBlank()) {
            throw AppException.badRequest(Messages.get("os.entrega.recebedor.required"));
        }
        if (status == StatusOS.FINALIZADA && statusEntrega != StatusEntrega.LIBERADA_PARA_ENTREGA) {
            throw AppException.conflict(Messages.get("os.entrega.nao.liberada", statusEntrega));
        }
        transicionar(StatusOS.ENTREGUE);
        this.statusEntrega = StatusEntrega.ENTREGUE;
        this.entregueEm = LocalDateTime.now(ZoneOffset.UTC);
        this.recebidoPor = recebidoPor.strip();
    }

    // ───────────── Compensações por evento ─────────────

    /**
     * Compensação da falha de cobrança (RN-014): {@code FINALIZADA →} status anterior à finalização.
     * Só vale para OS ainda {@code FINALIZADA}; a execução volta a andar, então a data de finalização é limpa.
     */
    public void reverterFinalizacao(StatusOS statusAnterior) {
        if (status != StatusOS.FINALIZADA || statusAnterior != StatusOS.EM_EXECUCAO) {
            throw AppException.conflict(Messages.get("os.transicao.invalida", status, statusAnterior));
        }
        transicionar(statusAnterior);
        this.execucaoFinalizadaEm = null;
    }

    /** Compensação da reserva recusada (RN-043): {@code AGUARDANDO_EXECUCAO → AGUARDANDO_APROVACAO}. */
    public void voltarParaAguardandoAprovacao() {
        transicionar(StatusOS.AGUARDANDO_APROVACAO);
        this.dataAprovacao = null;
    }

    // ───────────── Adendos (RN-020, RN-043) ─────────────

    /**
     * Guarda os itens de um adendo gerado (fora do escopo até aprovar). Reenvio do mesmo adendo
     * substitui os itens anteriores da mesma origem.
     */
    public void receberAdendo(UUID adendoUuid, List<ItemOs> itensDoAdendo) {
        garantirEmExecucao();
        itens.removeIf(i -> i.veioDe(adendoUuid));
        if (itensDoAdendo != null) {
            itens.addAll(itensDoAdendo);
        }
    }

    /**
     * Adendo aprovado: os itens passam ao escopo da OS, que segue {@code EM_EXECUCAO}.
     *
     * @return itens que entraram no escopo agora (vazio se o adendo é desconhecido ou já estava aprovado)
     */
    public List<ItemOs> aprovarAdendo(UUID adendoUuid) {
        garantirEmExecucao();
        List<ItemOs> aprovados = new ArrayList<>();
        for (int i = 0; i < itens.size(); i++) {
            ItemOs item = itens.get(i);
            if (item.veioDe(adendoUuid) && !item.isNoEscopo()) {
                ItemOs noEscopo = item.comNoEscopo(true);
                itens.set(i, noEscopo);
                aprovados.add(noEscopo);
            }
        }
        return aprovados;
    }

    /** Adendo reprovado ou expirado: retira os itens do adendo e segue com o escopo original. */
    public boolean descartarAdendo(UUID adendoUuid) {
        return itens.removeIf(i -> i.veioDe(adendoUuid));
    }

    /**
     * Adendo devolvido a pendente por reserva recusada (RN-043): os itens saem do escopo até a
     * reaprovação, mas são guardados para devolução.
     *
     * @return {@code true} se havia itens no escopo a retirar
     */
    public boolean devolverAdendoAPendente(UUID adendoUuid) {
        boolean alterou = false;
        for (int i = 0; i < itens.size(); i++) {
            ItemOs item = itens.get(i);
            if (item.veioDe(adendoUuid) && item.isNoEscopo()) {
                itens.set(i, item.comNoEscopo(false));
                alterou = true;
            }
        }
        return alterou;
    }

    /** Itens de peça (no escopo) do orçamento inicial, agrupados no pedido de reserva. */
    public List<ItemOs> pecasDoOrcamentoInicial() {
        return getItens().stream().filter(i -> i.isPeca() && i.getOrcamentoOrigemUuid() == null).toList();
    }

    // ───────────── Internos ─────────────

    private void transicionar(StatusOS destino) {
        if (!status.podeTransicionarPara(destino)) {
            throw AppException.conflict(Messages.get("os.transicao.invalida", status, destino));
        }
        this.status = destino;
    }

    private void garantirEmExecucao() {
        if (status != StatusOS.EM_EXECUCAO) {
            throw AppException.conflict(Messages.get("os.transicao.invalida", status, StatusOS.EM_EXECUCAO));
        }
    }

    private void garantirItensEditaveis() {
        if (status != StatusOS.RECEBIDA && status != StatusOS.EM_DIAGNOSTICO) {
            throw AppException.conflict(Messages.get("os.itens.nao.editaveis", status));
        }
    }

    private static void validarDados(UUID clienteUuid, UUID veiculoUuid, String descricaoProblema) {
        if (clienteUuid == null) {
            throw AppException.badRequest(Messages.get("os.cliente.required"));
        }
        if (veiculoUuid == null) {
            throw AppException.badRequest(Messages.get("os.veiculo.required"));
        }
        if (descricaoProblema == null || descricaoProblema.isBlank()) {
            throw AppException.badRequest(Messages.get("os.descricao.required"));
        }
    }

    private static String normalizar(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }
}

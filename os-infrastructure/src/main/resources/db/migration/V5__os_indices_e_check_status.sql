-- RN-031: consulta de OS não encerradas por cliente (Registry) e por peça (decisão técnica da CR-005).
CREATE INDEX idx_os_cliente_status ON ordens_de_servico (cliente_uuid, status);
CREATE INDEX idx_os_itens_referencia ON os_itens (referencia_uuid);

-- RN-013: ordenação da fila por status e antiguidade.
CREATE INDEX idx_os_status_created_at ON ordens_de_servico (status, created_at);

-- Alvo do DATA_MODEL §2.1.1: CHECK com a lista de status.
ALTER TABLE ordens_de_servico ADD CONSTRAINT ck_os_status CHECK (status IN (
    'RECEBIDA', 'EM_DIAGNOSTICO', 'AGUARDANDO_APROVACAO', 'AGUARDANDO_EXECUCAO',
    'EM_EXECUCAO', 'FINALIZADA', 'ENTREGUE', 'CANCELADA'));

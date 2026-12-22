-- RN-020, RN-043 (CR-005): orçamento ou adendo de origem do item (referência lógica ao Billing, sem FK, RN-051).
-- Nula nos itens anteriores à coluna. Itens de adendo ainda não aprovado ficam com is_active = false.
ALTER TABLE os_itens ADD COLUMN orcamento_origem_uuid UUID;

CREATE INDEX idx_os_itens_orcamento_origem ON os_itens (orcamento_origem_uuid);

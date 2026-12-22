-- RN-021: valor unitário e quantidade maiores que zero.
ALTER TABLE os_itens ADD CONSTRAINT ck_os_itens_valor_unitario_positivo CHECK (valor_unitario > 0);
ALTER TABLE os_itens ADD CONSTRAINT ck_os_itens_quantidade_positiva CHECK (quantidade > 0);

package com.fiap.mekano.os.infrastructure.client.dto;

import java.math.BigDecimal;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ServicoClientResponse(UUID uuid, String nome, String descricao, BigDecimal valorUnitario, Boolean isActive) {
}

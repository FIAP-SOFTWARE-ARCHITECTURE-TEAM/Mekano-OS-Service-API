package com.fiap.mekano.os.infrastructure.client.dto;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record VeiculoClientResponse(UUID uuid, UUID clienteUuid, Boolean isActive) {
}

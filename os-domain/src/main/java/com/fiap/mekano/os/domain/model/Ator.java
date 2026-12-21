package com.fiap.mekano.os.domain.model;

import java.util.Objects;

/**
 * Quem causou uma mudança de status (RN-006): usuário do token (claim {@code sub}) e perfil.
 * Transições disparadas por evento usam {@link #SISTEMA}.
 */
public record Ator(String usuarioId, String perfil) {

    public static final String PERFIL_SISTEMA = "SISTEMA";

    /** Autor das transições aplicadas por evento (usuário e perfil {@code SISTEMA}). */
    public static final Ator SISTEMA = new Ator(PERFIL_SISTEMA, PERFIL_SISTEMA);

    public Ator {
        Objects.requireNonNull(usuarioId, "usuarioId é obrigatório");
        Objects.requireNonNull(perfil, "perfil é obrigatório");
    }
}

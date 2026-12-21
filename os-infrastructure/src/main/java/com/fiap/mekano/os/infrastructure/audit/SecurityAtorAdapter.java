package com.fiap.mekano.os.infrastructure.audit;

import java.util.Set;

import com.fiap.mekano.os.domain.model.Ator;
import com.fiap.mekano.os.domain.port.out.AtorPort;

import io.quarkus.logging.Log;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;

/**
 * Resolve o autor do comando a partir do JWT da requisição (RN-006): usuário = principal ({@code sub}) e
 * perfil = papel de maior alcance em {@code groups}. Sem requisição ou sem identidade, é o sistema.
 */
@ApplicationScoped
public class SecurityAtorAdapter implements AtorPort {

    private static final int LIMITE_USUARIO = 100;

    private final Instance<SecurityIdentity> identity;

    public SecurityAtorAdapter(Instance<SecurityIdentity> identity) {
        this.identity = identity;
    }

    @Override
    public Ator atual() {
        try {
            SecurityIdentity atual = identity.get();
            if (atual == null || atual.isAnonymous()) {
                return Ator.SISTEMA;
            }
            String usuario = atual.getPrincipal().getName();
            if (usuario == null || usuario.isBlank()) {
                return Ator.SISTEMA;
            }
            String perfil = perfilDe(atual.getRoles());
            return new Ator(truncar(usuario), perfil);
        } catch (RuntimeException e) {
            // Falhar é melhor que gravar no histórico uma ação humana como se fosse do sistema (RN-006).
            Log.error("Falha ao identificar o autor do comando", e);
            throw e;
        }
    }

    /** Administrador herda os demais perfis, então vem primeiro (SECURITY §2.1). */
    static String perfilDe(Set<String> roles) {
        if (roles.contains("administrador")) {
            return "ADMINISTRADOR";
        }
        if (roles.contains("recepcionista")) {
            return "RECEPCIONISTA";
        }
        if (roles.contains("mecanico")) {
            return "MECANICO";
        }
        if (roles.contains("almoxarife")) {
            return "ALMOXARIFE";
        }
        if (roles.contains("cliente")) {
            return "CLIENTE";
        }
        return Ator.PERFIL_SISTEMA; // token de serviço (service:*) ou perfil desconhecido
    }

    private static String truncar(String usuario) {
        return usuario.length() > LIMITE_USUARIO ? usuario.substring(0, LIMITE_USUARIO) : usuario;
    }
}

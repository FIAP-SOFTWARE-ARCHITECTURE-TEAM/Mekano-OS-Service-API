package com.fiap.mekano.os.rest.api.security;

import java.util.Set;

import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.SecurityIdentityAugmentor;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.context.ApplicationScoped;

/**
 * O administrador herda os perfis de recepcionista, mecânico e almoxarife (RN-046, SECURITY §2.1). O token
 * traz um único perfil em {@code groups}; a herança é aplicada aqui, na validação.
 */
@ApplicationScoped
public class PerfisAdministradorAugmentor implements SecurityIdentityAugmentor {

    static final String ADMINISTRADOR = "administrador";
    static final Set<String> HERDADOS = Set.of("recepcionista", "mecanico", "almoxarife");

    @Override
    public Uni<SecurityIdentity> augment(SecurityIdentity identity, AuthenticationRequestContext context) {
        if (identity.isAnonymous() || !identity.getRoles().contains(ADMINISTRADOR)) {
            return Uni.createFrom().item(identity);
        }
        return Uni.createFrom().item(QuarkusSecurityIdentity.builder(identity).addRoles(HERDADOS).build());
    }
}

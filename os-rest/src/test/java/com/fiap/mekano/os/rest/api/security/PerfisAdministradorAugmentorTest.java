package com.fiap.mekano.os.rest.api.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;

class PerfisAdministradorAugmentorTest {

    private final PerfisAdministradorAugmentor augmentor = new PerfisAdministradorAugmentor();

    private SecurityIdentity aumentar(SecurityIdentity identity) {
        return augmentor.augment(identity, null).await().indefinitely();
    }

    @Test
    void administradorHerdaRecepcionistaMecanicoEAlmoxarife() {
        var identity = QuarkusSecurityIdentity.builder()
                .setPrincipal(() -> "u").addRole("administrador").build();

        assertThat(aumentar(identity).getRoles())
                .containsExactlyInAnyOrder("administrador", "recepcionista", "mecanico", "almoxarife");
    }

    @Test
    void outrosPerfisEAnonimoNaoMudam() {
        var mecanico = QuarkusSecurityIdentity.builder().setPrincipal(() -> "u").addRole("mecanico").build();
        assertThat(aumentar(mecanico).getRoles()).containsExactly("mecanico");

        var cliente = QuarkusSecurityIdentity.builder().setPrincipal(() -> "u").addRole("cliente").build();
        assertThat(aumentar(cliente).getRoles()).containsExactly("cliente");

        var anonimo = QuarkusSecurityIdentity.builder().setAnonymous(true).build();
        assertThat(aumentar(anonimo).isAnonymous()).isTrue();
    }
}

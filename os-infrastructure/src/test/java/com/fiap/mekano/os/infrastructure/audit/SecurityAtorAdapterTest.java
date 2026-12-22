package com.fiap.mekano.os.infrastructure.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.security.Principal;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.fiap.mekano.os.domain.model.Ator;

import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.inject.Instance;

class SecurityAtorAdapterTest {

    @SuppressWarnings("unchecked")
    private SecurityAtorAdapter adapterCom(SecurityIdentity identity) {
        Instance<SecurityIdentity> instance = mock(Instance.class);
        when(instance.get()).thenReturn(identity);
        return new SecurityAtorAdapter(instance);
    }

    private SecurityIdentity identity(String sub, Set<String> roles) {
        SecurityIdentity identity = mock(SecurityIdentity.class);
        Principal principal = () -> sub;
        when(identity.isAnonymous()).thenReturn(false);
        when(identity.getPrincipal()).thenReturn(principal);
        when(identity.getRoles()).thenReturn(roles);
        return identity;
    }

    @Test
    void perfilEscolhidoPeloPapelDeMaiorAlcance() {
        assertThat(adapterCom(identity("u1", Set.of("recepcionista", "mecanico", "administrador"))).atual())
                .isEqualTo(new Ator("u1", "ADMINISTRADOR"));
        assertThat(adapterCom(identity("u2", Set.of("recepcionista"))).atual().perfil()).isEqualTo("RECEPCIONISTA");
        assertThat(adapterCom(identity("u3", Set.of("mecanico"))).atual().perfil()).isEqualTo("MECANICO");
        assertThat(adapterCom(identity("u4", Set.of("almoxarife"))).atual().perfil()).isEqualTo("ALMOXARIFE");
        assertThat(adapterCom(identity("u5", Set.of("cliente"))).atual().perfil()).isEqualTo("CLIENTE");
        assertThat(adapterCom(identity("svc", Set.of("service:execution"))).atual().perfil()).isEqualTo("SISTEMA");
    }

    @Test
    void semIdentidadeOuAnonimoEhOSistema() {
        SecurityIdentity anonimo = mock(SecurityIdentity.class);
        when(anonimo.isAnonymous()).thenReturn(true);
        assertThat(adapterCom(anonimo).atual()).isEqualTo(Ator.SISTEMA);
        assertThat(adapterCom(null).atual()).isEqualTo(Ator.SISTEMA);
        assertThat(adapterCom(identity(" ", Set.of("mecanico"))).atual()).isEqualTo(Ator.SISTEMA);
    }

    @Test
    @SuppressWarnings("unchecked")
    void falhaAoResolverIdentidadeNaoViraSistema() {
        Instance<SecurityIdentity> quebrado = mock(Instance.class);
        when(quebrado.get()).thenThrow(new IllegalStateException("sem requisição"));
        SecurityAtorAdapter adapter = new SecurityAtorAdapter(quebrado);
        assertThatThrownBy(adapter::atual).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void usuarioLongoETruncadoEm100() {
        assertThat(adapterCom(identity("x".repeat(300), Set.of("mecanico"))).atual().usuarioId()).hasSize(100);
    }
}

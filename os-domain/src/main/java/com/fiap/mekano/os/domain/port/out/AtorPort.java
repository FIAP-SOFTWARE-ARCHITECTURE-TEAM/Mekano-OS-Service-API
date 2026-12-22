package com.fiap.mekano.os.domain.port.out;

import com.fiap.mekano.os.domain.model.Ator;

/** Quem está executando o comando corrente (usuário e perfil do JWT); {@link Ator#SISTEMA} sem requisição. */
public interface AtorPort {

    Ator atual();
}

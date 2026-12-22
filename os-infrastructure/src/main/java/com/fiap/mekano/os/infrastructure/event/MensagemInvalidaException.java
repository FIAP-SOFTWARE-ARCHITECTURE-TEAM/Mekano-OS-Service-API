package com.fiap.mekano.os.infrastructure.event;

/**
 * Mensagem ilegível ou incompleta (JSON inválido, {@code eventId} ou {@code osUuid} ausentes, tipos mal
 * formados). Vai direto à DLQ, sem novas entregas (RN-047, ERR-015).
 */
public class MensagemInvalidaException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    public MensagemInvalidaException(String message) {
        super(message);
    }

    public MensagemInvalidaException(String message, Throwable cause) {
        super(message, cause);
    }
}

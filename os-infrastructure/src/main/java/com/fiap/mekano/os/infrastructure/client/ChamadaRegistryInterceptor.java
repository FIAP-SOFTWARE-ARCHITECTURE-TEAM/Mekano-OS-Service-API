package com.fiap.mekano.os.infrastructure.client;

import org.eclipse.microprofile.faulttolerance.exceptions.FaultToleranceException;

import com.fiap.mekano.os.domain.exception.AppException;
import com.fiap.mekano.os.domain.exception.Messages;

import io.quarkus.logging.Log;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

/**
 * Traduz a falha do Registry (5xx, conexão, timeout, circuito aberto) em 503. A recusa (401/403)
 * do token de serviço também é 503: o erro não é de quem chamou a OS. Os demais 4xx mantêm o
 * status (a mensagem é trocada na borda REST). Fica por fora dos interceptores de Fault
 * Tolerance, que lançam o timeout e o circuito aberto.
 */
@ChamadaRegistry
@Interceptor
@Priority(Interceptor.Priority.LIBRARY_BEFORE)
public class ChamadaRegistryInterceptor {

    private final ServiceTokenProvider tokens;

    @Inject
    public ChamadaRegistryInterceptor(ServiceTokenProvider tokens) {
        this.tokens = tokens;
    }

    @AroundInvoke
    Object traduzirFalha(InvocationContext contexto) throws Exception {
        try {
            return contexto.proceed();
        } catch (WebApplicationException e) {
            int status = e.getResponse().getStatus();
            if (tokens.configurado() && (status == 401 || status == 403)) {
                tokens.invalidar();
                throw indisponivel(e);
            }
            if (e.getResponse().getStatusInfo().getFamily() == Response.Status.Family.CLIENT_ERROR) {
                Log.warnf("Registry recusou a consulta: %s", e.getMessage());
                throw e;
            }
            throw indisponivel(e);
        } catch (ProcessingException | FaultToleranceException e) {
            throw indisponivel(e);
        }
    }

    private static AppException indisponivel(RuntimeException causa) {
        Log.warnf(causa, "Registry indisponível: %s", causa.getMessage());
        return AppException.unavailable(Messages.get("dependencia.indisponivel"));
    }
}

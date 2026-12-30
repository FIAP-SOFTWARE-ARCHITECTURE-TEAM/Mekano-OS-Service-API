package com.fiap.mekano.os.rest.api.exception;

import com.fiap.mekano.os.domain.exception.AppException;
import com.fiap.mekano.os.domain.exception.Messages;

import io.quarkus.logging.Log;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.UnauthorizedException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

/** Converte exceções em {@code application/problem+json}. */
@Provider
@ApplicationScoped
public class ApiExceptionMapper implements ExceptionMapper<Throwable> {

    private static final String PROBLEM_JSON = "application/problem+json";

    @Context
    UriInfo uriInfo;

    @Override
    public Response toResponse(Throwable exception) {
        if (exception instanceof AppException app) {
            return build(app.getStatus(), app.getMessage());
        }
        if (exception instanceof UnauthorizedException || exception instanceof AuthenticationFailedException) {
            return build(401, detalhe(401));
        }
        if (exception instanceof ForbiddenException) {
            return build(403, detalhe(403));
        }
        if (exception instanceof WebApplicationException web) {
            // a mensagem da exceção pode citar classes e métodos (REST client): nunca vai no corpo
            int status = web.getResponse().getStatus();
            Log.debugf(web, "WebApplicationException %d: %s", status, web.getMessage());
            return build(status, detalhe(status));
        }
        Log.errorf(exception, "Unhandled exception: %s", exception.getMessage());
        return build(500, detalhe(500));
    }

    private static String detalhe(int status) {
        return switch (status) {
            case 400 -> Messages.get("requisicao.invalida");
            case 401 -> Messages.get("token.invalido");
            case 403 -> Messages.get("perfil.sem.permissao");
            case 404 -> Messages.get("recurso.nao.encontrado");
            case 409 -> Messages.get("recurso.conflito");
            default -> Messages.get(status < 500 ? "requisicao.recusada" : "erro.interno");
        };
    }

    private Response build(int status, String detail) {
        String title = Response.Status.fromStatusCode(status) != null
                ? Response.Status.fromStatusCode(status).getReasonPhrase()
                : "Error";
        String instance = uriInfo != null ? uriInfo.getPath() : null;
        ProblemDetail body = new ProblemDetail("about:blank", title, status, detail, instance, null);
        return Response.status(status).type(PROBLEM_JSON).entity(body).build();
    }
}

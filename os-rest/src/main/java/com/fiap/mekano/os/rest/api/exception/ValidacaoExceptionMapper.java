package com.fiap.mekano.os.rest.api.exception;

import java.util.Comparator;
import java.util.List;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

/**
 * Erros de Bean Validation em {@code application/problem+json} com {@code errors[{field,message}]}. Mais
 * específico que o mapper padrão do Quarkus, por isso tem precedência.
 */
@Provider
public class ValidacaoExceptionMapper implements ExceptionMapper<ConstraintViolationException> {

    @Context
    UriInfo uriInfo;

    @Override
    public Response toResponse(ConstraintViolationException exception) {
        List<ProblemDetail.FieldError> errors = exception.getConstraintViolations().stream()
                .map(v -> new ProblemDetail.FieldError(campo(v), v.getMessage()))
                .sorted(Comparator.comparing(ProblemDetail.FieldError::field)
                        .thenComparing(ProblemDetail.FieldError::message))
                .toList();
        ProblemDetail body = new ProblemDetail("about:blank", Response.Status.BAD_REQUEST.getReasonPhrase(),
                400, "Dados de entrada inválidos", uriInfo == null ? null : uriInfo.getPath(), errors);
        return Response.status(400).type("application/problem+json").entity(body).build();
    }

    /** Caminho do campo no corpo, sem os nomes do método e do parâmetro ({@code itens[0].quantidade}). */
    private static String campo(ConstraintViolation<?> violacao) {
        StringBuilder campo = new StringBuilder();
        String parametro = "";
        for (Path.Node no : violacao.getPropertyPath()) {
            if (no.getKind() == ElementKind.METHOD) {
                continue;
            }
            if (no.getKind() == ElementKind.PARAMETER) {
                parametro = no.getName();
                continue;
            }
            if (no.isInIterable() && no.getIndex() != null) {
                campo.append('[').append(no.getIndex()).append(']');
            }
            if (no.getName() != null && !no.getName().startsWith("<")) {
                campo.append(campo.isEmpty() ? "" : ".").append(no.getName());
            }
        }
        return campo.isEmpty() ? parametro : campo.toString();
    }
}

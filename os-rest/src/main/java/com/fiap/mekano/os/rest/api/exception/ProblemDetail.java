package com.fiap.mekano.os.rest.api.exception;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Problem Details (RFC 7807). */
public record ProblemDetail(String type, String title, int status, String detail, String instance,
                            @JsonInclude(JsonInclude.Include.NON_NULL) List<FieldError> errors) {

    /** Campo recusado na validação de entrada (400). */
    public record FieldError(String field, String message) {
    }
}

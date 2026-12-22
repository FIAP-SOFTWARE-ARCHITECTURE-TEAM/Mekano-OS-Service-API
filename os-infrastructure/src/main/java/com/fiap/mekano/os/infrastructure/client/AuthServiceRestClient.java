package com.fiap.mekano.os.infrastructure.client;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;

/** Login de serviço na função de login do Mekano-Serverless (RN-046, RN-063). */
@Path("/auth/token/servico")
@RegisterRestClient(configKey = "auth-api")
public interface AuthServiceRestClient {

    @POST
    Token login(Credentials credentials);

    record Credentials(String identificador, String segredo) {
        @Override
        public String toString() {
            return "Credentials[identificador=" + identificador + ", segredo=***]";
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Token(@JsonProperty("access_token") String accessToken,
                 @JsonProperty("expires_in") long expiresIn) {
        @Override
        public String toString() {
            return "Token[expiresIn=" + expiresIn + "]";
        }
    }
}

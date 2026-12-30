package com.fiap.mekano.os.rest.api;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/** Registry e função de login falsos, em HTTP real, com falhas programáveis. */
public class DependenciaStub implements QuarkusTestResourceLifecycleManager {

    /** Encerra a conexão sem responder. */
    static final int SEM_RESPOSTA = -1;
    /** Responde só depois do tempo limite da chamada. */
    static final int LENTO = -2;

    static volatile int registryStatus = 200;
    static volatile String registryRecurso = "";
    static volatile int loginStatus = 200;

    private HttpServer server;
    private ExecutorService executor;

    static void normal() {
        registryStatus = 200;
        registryRecurso = "";
        loginStatus = 200;
    }

    @Override
    public Map<String, String> start() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        executor = Executors.newCachedThreadPool();
        server.setExecutor(executor);
        server.createContext("/auth/token/servico", this::login);
        server.createContext("/api/v4", this::registry);
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        return Map.of(
                "quarkus.rest-client.registry-api.url", url,
                "quarkus.rest-client.auth-api.url", url,
                "mekano.auth.service-secret", "segredo-de-teste");
    }

    @Override
    public void stop() {
        server.stop(0);
        executor.shutdownNow();
    }

    private void login(HttpExchange exchange) throws IOException {
        // expires_in = 0: nada fica em cache e cada chamada ao Registry faz um novo login
        responder(exchange, loginStatus, "{\"access_token\":\"token-os\",\"expires_in\":0}");
    }

    private void registry(HttpExchange exchange) throws IOException {
        String[] partes = exchange.getRequestURI().getPath().split("/");
        String recurso = partes[3];
        String uuid = partes[4];
        int status = registryRecurso.isEmpty() || registryRecurso.equals(recurso) ? registryStatus : 200;
        String corpo = "{\"uuid\":\"" + uuid + "\",\"isActive\":true,\"clienteUuid\":\""
                + RegistryIndisponivelResourceTest.CLIENTE_DO_VEICULO + "\",\"descricao\":\"Item\","
                + "\"valorUnitario\":10.00}";
        responder(exchange, status, corpo);
    }

    private void responder(HttpExchange exchange, int status, String corpo) throws IOException {
        exchange.getRequestBody().readAllBytes();
        if (status == SEM_RESPOSTA) {
            exchange.close();
            return;
        }
        if (status == LENTO) {
            try {
                Thread.sleep(2500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            status = 200;
        }
        byte[] bytes = (status == 200 ? corpo : "{\"detail\":\"stacktrace interno do servidor\"}")
                .getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}

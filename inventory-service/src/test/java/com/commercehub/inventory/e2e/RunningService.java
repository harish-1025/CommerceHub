package com.commercehub.inventory.e2e;

import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

final class RunningService implements AutoCloseable {
    private final Process process;
    private final String url;

    private RunningService(Process process, int port) {
        this.process = process;
        this.url = "http://127.0.0.1:" + port;
    }

    static RunningService start(String name, Path jar, PostgreSQLContainer database, TestIssuer issuer,
                                Map<String, String> settings, String probe, int expectedStatus) throws Exception {
        int port;
        try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = socket.getLocalPort();
        }
        Path log = Path.of("target", "cross-service-logs", name + ".log").toAbsolutePath();
        Files.createDirectories(log.getParent());
        String java = ProcessHandle.current().info().command().orElseThrow();
        var builder = new ProcessBuilder(java, "-jar", jar.toAbsolutePath().toString());
        builder.redirectErrorStream(true).redirectOutput(log.toFile());
        var env = builder.environment();
        String prefix = name.toUpperCase(Locale.ROOT);
        env.put("SERVER_ADDRESS", "127.0.0.1");
        env.put(prefix + "_PORT", String.valueOf(port));
        env.put(prefix + "_DB_URL", "jdbc:postgresql://" + database.getHost() + ":" + database.getMappedPort(5432)
                + "/commercehub_" + name + "_db");
        env.put(prefix + "_DB_USER", "commercehub_" + name);
        env.put(prefix + "_DB_PASSWORD", "test-only");
        env.put(prefix + "_OIDC_AUDIENCE", name + "-service");
        env.put("OIDC_ISSUER_URI", issuer.url());
        env.put("SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWK_SET_URI", issuer.url() + "/keys");
        env.putAll(settings);

        var service = new RunningService(builder.start(), port);
        try {
            service.awaitReady(probe, expectedStatus, log);
            return service;
        } catch (Exception failure) {
            service.close();
            throw failure;
        }
    }

    String url() {
        return url;
    }

    private void awaitReady(String probe, int expectedStatus, Path log) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(90).toNanos();
        var request = HttpRequest.newBuilder(URI.create(url + probe)).timeout(Duration.ofSeconds(2)).GET().build();
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()) {
            while (process.isAlive() && System.nanoTime() < deadline) {
                try {
                    if (client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == expectedStatus) {
                        return;
                    }
                } catch (IOException starting) {
                    // The embedded web server may not be listening yet.
                }
                Thread.sleep(250);
            }
        }
        throw new IOException("Service did not become ready. See " + log);
    }

    @Override
    public void close() throws InterruptedException {
        process.destroy();
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
            process.destroyForcibly().waitFor();
        }
    }
}

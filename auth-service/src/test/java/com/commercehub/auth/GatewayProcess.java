package com.commercehub.auth;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;

final class GatewayProcess implements AutoCloseable {

    private final Process process;
    private final Path log;

    private GatewayProcess(Process process, Path log) {
        this.process = process;
        this.log = log;
    }

    static Path jar(String module) {
        Path target = Path.of("..", module, "target");
        try (var files = Files.list(target)) {
            return files.filter(path -> path.getFileName().toString().endsWith(".jar")).findFirst()
                    .orElseThrow(() -> new IllegalStateException("Package " + module + " before the gateway contract"));
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + target, e);
        }
    }

    static GatewayProcess start(String module, Map<String, String> env) throws IOException {
        Path log = Path.of("target", "gateway-logs", module + ".log");
        Files.createDirectories(log.getParent());
        var launch = new ProcessBuilder(ProcessHandle.current().info().command().orElseThrow(),
                "-Xmx256m", "-jar", jar(module).toAbsolutePath().toString());
        launch.environment().putAll(env);
        Process child = launch.redirectErrorStream(true).redirectOutput(log.toFile()).start();
        return new GatewayProcess(child, log);
    }

    void checkRunning() {
        if (!process.isAlive()) {
            throw new IllegalStateException("Service exited with " + process.exitValue() + ". See " + log);
        }
    }

    @Override
    public void close() throws InterruptedException {
        process.destroy();
        if (!process.waitFor(20, TimeUnit.SECONDS)) {
            process.destroyForcibly().waitFor();
        }
    }
}

package com.commercehub.discovery;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;

final class ServiceProcess implements AutoCloseable {

    private final Process process;
    private final Path log;

    private ServiceProcess(Process process, Path log) {
        this.process = process;
        this.log = log;
    }

    static ServiceProcess start(String module, Map<String, String> settings) throws IOException {
        Path build = Path.of("..", module, "target");
        Path jar;
        try (var files = Files.list(build)) {
            jar = files.filter(path -> path.getFileName().toString().endsWith(".jar"))
                    .findFirst().orElseThrow(() -> new IOException("Package " + module + " before running this profile"));
        }
        Path log = Path.of("target", "discovery-logs", module + ".log");
        Files.createDirectories(log.getParent());
        var command = new ProcessBuilder(ProcessHandle.current().info().command().orElseThrow(),
                "-Xmx256m", "-jar", jar.toAbsolutePath().toString());
        command.environment().putAll(settings);
        command.redirectErrorStream(true).redirectOutput(log.toFile());
        return new ServiceProcess(command.start(), log);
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

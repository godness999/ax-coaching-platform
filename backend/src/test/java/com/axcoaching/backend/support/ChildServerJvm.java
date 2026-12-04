package com.axcoaching.backend.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * W2-3-7A-R1-3: a second server process ({@code BackendApplication} from the main classes and dependencies only, no
 * test classes) on the isolated schema, started the way {@code AiJobAcceptanceTwoServersMysqlTest} starts its child:
 * the target is validated by {@link IsolatedMysqlInitializer#validateTarget}, the datasource and Flyway schema come
 * from {@link IsolatedMysqlServerConfiguration} (no development settings, no inherited AI or DB variables), the
 * server binds 127.0.0.1 only and the limits are the defaults (2 running, 10 unfinished, 5 per 60 s). Only processes
 * this class started are stopped or killed; their temporary directories under {@code build/tmp} are removed.
 */
public final class ChildServerJvm implements AutoCloseable {
    private final Process process;
    private final int port;
    private final Path home;
    private final String name;

    private ChildServerJvm(Process process, int port, Path home, String name) {
        this.process = process;
        this.port = port;
        this.home = home;
        this.name = name;
    }

    /**
     * The longest a real test waits for a child's health (R3: 45 s → 120 s, see API.md B14.15). It is a ceiling only:
     * the loop returns on the first 200 and fails at once when the child exits. Same limit as
     * {@code FlywayEmptySchemaServerMysqlTest}; test-only, the product's start-up is not affected.
     */
    public static final Duration DEFAULT_START_LIMIT = Duration.ofSeconds(120);

    /** Starts a child with {@code ai.provider} and further {@code --key=value} settings; waits for its health. */
    public static ChildServerJvm start(String name, String provider, String... settings) throws Exception {
        return start(name, provider, DEFAULT_START_LIMIT, settings);
    }

    /**
     * Same with an explicit readiness limit (only the diagnostics test shortens it). A failed start keeps its
     * evidence first ({@link ChildStartDiagnostics#capture}), then stops this child and removes its directory.
     */
    public static ChildServerJvm start(String name, String provider, Duration startLimit, String... settings) throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        String schema = IsolatedMysqlInitializer.validateTarget(url, user, password);

        // Gradle hands the worker its entries with doubled backslashes on Windows: normalize to single slashes
        List<String> classpath = Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
                .map(entry -> entry.replace('\\', '/').replaceAll("/+", "/"))
                .filter(entry -> !isTestOutput(entry)).toList();
        assertThat(classpath).as("the application's main classes must be on the test classpath")
                .anyMatch(entry -> entry.endsWith("classes/java/main"));

        Path home = Files.createTempDirectory(Path.of("build", "tmp").toAbsolutePath(), "r13-" + name + "-");
        Path work = Files.createDirectory(home.resolve("work"));
        String isolatedConfig = IsolatedMysqlServerConfiguration.copyTo(home);
        Path argfile = home.resolve("classpath.args");
        Files.writeString(argfile, "-cp \"" + String.join(File.pathSeparator, classpath) + "\"\n", StandardCharsets.UTF_8);
        int childPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            childPort = socket.getLocalPort();
        }
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "@" + argfile, "com.axcoaching.backend.BackendApplication",
                "--server.address=127.0.0.1", "--server.port=" + childPort,
                "--ai.provider=" + provider, "--ai.max-running=2", "--ai.max-unfinished=10",
                "--ai.rate-limit=5", "--ai.rate-window=60s",
                isolatedConfig, "--spring.main.banner-mode=off"));
        command.addAll(List.of(settings));
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(work.toFile())
                .redirectErrorStream(true)
                .redirectOutput(home.resolve("server.log").toFile());
        IsolatedMysqlServerConfiguration.configureEnvironment(builder, schema, url, user, password);
        Path log = home.resolve("server.log");
        long begin = System.nanoTime();
        ChildServerJvm child = new ChildServerJvm(builder.start(), childPort, home, name);
        String lastProbe = "no probe finished yet";
        try (HttpClient client = HttpClient.newHttpClient()) {
            long deadline = begin + startLimit.toNanos();
            while (System.nanoTime() < deadline) {
                if (!child.process.isAlive()) {
                    throw ChildStartDiagnostics.capture(name, child.process, childPort, log, startLimit,
                            (System.nanoTime() - begin) / 1_000_000, "child exited with code " + child.process.exitValue(), lastProbe);
                }
                try {
                    // AUTH-1-2A-R1: 인증 체인이 /actuator/health까지 401로 막으므로(health 공개 여부는 AUTH-1-2B 결정), 설계상
                    // 공개인 CSRF 토큰 조회가 200을 줄 때를 준비 완료로 본다. 인증·CSRF 검사를 끄거나 우회하지 않는다.
                    HttpResponse<String> health = client.send(HttpRequest.newBuilder(
                            URI.create("http://127.0.0.1:" + childPort + "/api/auth/csrf")).timeout(Duration.ofSeconds(2)).build(),
                            HttpResponse.BodyHandlers.ofString());
                    lastProbe = "HTTP " + health.statusCode();
                    if (health.statusCode() == 200) {
                        ChildStartDiagnostics.started(name, child.process, childPort, log, (System.nanoTime() - begin) / 1_000_000, startLimit);
                        return child;
                    }
                } catch (IOException notYet) {
                    lastProbe = notYet.getClass().getSimpleName() + ": " + notYet.getMessage();   // the listener is not open yet
                }
                TimeUnit.MILLISECONDS.sleep(100);
            }
            throw ChildStartDiagnostics.capture(name, child.process, childPort, log, startLimit,
                    (System.nanoTime() - begin) / 1_000_000, "readiness timeout, process still alive", lastProbe);
        } catch (Exception | AssertionError failure) {
            child.close();
            throw failure;
        }
    }

    public int port() { return port; }
    public long pid() { return process.pid(); }
    public boolean alive() { return process.isAlive(); }
    public String name() { return name; }

    /** Last lines of the child's log (for a failing assertion's message). */
    public String logTail() {
        try {
            List<String> lines = Files.readAllLines(home.resolve("server.log"), StandardCharsets.UTF_8);
            return String.join("\n", lines.subList(Math.max(0, lines.size() - 40), lines.size()));
        } catch (IOException e) {
            return "(log unavailable: " + e.getMessage() + ")";
        }
    }

    /** Lines of the child's log containing {@code fragment}. */
    public List<String> logLines(String fragment) throws IOException {
        if (!Files.exists(home.resolve("server.log"))) return List.of();
        return Files.readAllLines(home.resolve("server.log"), StandardCharsets.UTF_8).stream()
                .filter(line -> line.contains(fragment)).toList();
    }

    /**
     * {@link Process#destroyForcibly()} of this child only (TerminateProcess on Windows: no shutdown hook, no
     * graceful pool or worker shutdown) and waits until the operating system reports the process gone.
     */
    public void kill() throws InterruptedException {
        long pid = process.pid();
        process.destroyForcibly();
        assertThat(process.waitFor(20, TimeUnit.SECONDS)).as("killed child exited").isTrue();
        assertThat(process.isAlive()).isFalse();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false) && System.nanoTime() < deadline) {
            TimeUnit.MILLISECONDS.sleep(20);
        }
        assertThat(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)).as("pid " + pid + " gone").isFalse();
    }

    /** Graceful stop first; force only this process if it does not end in time; removes its directory. */
    @Override public void close() throws Exception {
        if (process.isAlive()) {
            process.destroy();
            if (!process.waitFor(20, TimeUnit.SECONDS)) process.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
        }
        assertThat(process.isAlive()).isFalse();
        Path expected = Path.of("build", "tmp").toRealPath();
        Path target = home.toRealPath();
        assertThat(target.getParent()).isEqualTo(expected);
        for (int attempt = 0; attempt < 20 && Files.exists(target); attempt++) {
            try (var files = Files.walk(target)) {
                files.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(path -> path.toFile().delete());
            }
            if (Files.exists(target)) TimeUnit.MILLISECONDS.sleep(250);
        }
        assertThat(Files.exists(target)).isFalse();
    }

    private static boolean isTestOutput(String entry) {
        return entry.endsWith("classes/java/test") || entry.endsWith("resources/test")
                || entry.contains("/build/classes/java/test/") || entry.contains("gradle-worker");
    }
}

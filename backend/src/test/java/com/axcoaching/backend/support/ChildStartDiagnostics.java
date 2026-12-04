package com.axcoaching.backend.support;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * W2-3-7A-R1-4-R2: what is kept when a test's child server JVM does not become healthy. The launchers
 * ({@link ChildServerJvm} and the inline starter of {@code AiJobAcceptanceTwoServersMysqlTest}) delete the child's
 * home directory, and with it {@code server.log}, right after a failed start; R1-4-R1's three-minute window of start
 * failures therefore left no evidence. {@link #capture} runs before that deletion and writes a uniquely named
 * directory under {@code build/child-start-failures} (never reused or overwritten): the report, the redacted child
 * log, a thread dump of the still-running child (when {@code jcmd} is available), the child's startup stages, the
 * host memory and CPU, the Java processes, and the isolated MySQL's connection counts and sessions. Nothing is
 * changed in the database (read-only queries on a short, separate connection) and the start limits of the launchers
 * are untouched. DB password, Authorization headers and API keys are never written (exact value and keyword
 * redaction); request bodies are not logged by the child at the default level.
 */
public final class ChildStartDiagnostics {
    static final Path ROOT = Path.of("build", "child-start-failures");
    private static final AtomicInteger SEQUENCE = new AtomicInteger();
    private static final int LOG_LIMIT = 2_000_000;
    private static final int DUMP_LIMIT = 300_000;
    private static final Pattern SENSITIVE = Pattern.compile("(?i)authorization|bearer\\s|api[-_]?key|password|secret|token=");
    private static final List<String> STAGES = List.of("Starting BackendApplication", "HikariPool-1 - Starting",
            "HikariPool-1 - Start completed", "Flyway", "Initialized JPA EntityManagerFactory", "Tomcat initialized",
            "Tomcat started on port", "Started BackendApplication");

    private ChildStartDiagnostics() {}

    /** A failed child start whose diagnostics were already preserved in {@link #directory()}. */
    public static final class ChildStartFailure extends AssertionError {
        private final String directory;

        ChildStartFailure(String message, Path directory) {
            super(message);
            this.directory = directory == null ? null : directory.toString();
        }

        public Path directory() { return directory == null ? null : Path.of(directory); }
    }

    /** One line per healthy start (stdout of the test JVM): who, where, how long, and the child's own start time. */
    public static void started(String name, Process process, int port, Path log, long elapsedMs, Duration limit) {
        String own = lines(log).stream().filter(line -> line.contains("Started BackendApplication in")).findFirst()
                .map(line -> line.substring(line.indexOf("Started BackendApplication in"))).orElse("(not in log)");
        System.out.printf("W2-3-7A-R2 child JVM started name=%s pid=%d port=%d readyAfterMs=%d limitS=%d own=[%s] db=[%s]%n",
                name, process.pid(), port, elapsedMs, limit.toSeconds(), own, connectionCounts());
    }

    /**
     * Preserves the evidence of a failed start and returns the failure to throw; the child may still be running
     * (its thread dump is taken here) and its directory still exists.
     */
    public static ChildStartFailure capture(String name, Process process, int port, Path log, Duration limit,
            long elapsedMs, String reason, String lastProbe) {
        Path directory = null;
        String message = "child server " + name + " did not start within " + limit.toSeconds() + " s (" + reason + ")";
        try {
            Instant now = Instant.now();
            String runId = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC).format(now)
                    + "-p" + process.pid() + "-" + name.replaceAll("[^A-Za-z0-9_-]", "_") + "-" + SEQUENCE.incrementAndGet();
            directory = Files.createDirectories(ROOT.toAbsolutePath()).resolve(runId);
            Files.createDirectory(directory);
            boolean alive = process.isAlive();
            StringBuilder report = new StringBuilder();
            report.append("runId=").append(runId).append('\n')
                    .append("test=").append(testFrame()).append('\n')
                    .append("child=").append(name).append(" pid=").append(process.pid()).append(" port=").append(port).append('\n')
                    .append("startedAt=").append(now.minusMillis(elapsedMs)).append(" failedAt=").append(now).append('\n')
                    .append("elapsedMs=").append(elapsedMs).append(" limitS=").append(limit.toSeconds()).append('\n')
                    .append("reason=").append(reason).append('\n')
                    .append("alive=").append(alive).append(alive ? "" : " exitCode=" + process.exitValue()).append('\n')
                    .append("lastReadinessProbe=").append(lastProbe).append('\n')
                    .append("parentTestJvm pid=").append(ProcessHandle.current().pid()).append(" maxHeapMB=")
                    .append(Runtime.getRuntime().maxMemory() / (1024 * 1024)).append('\n')
                    .append("host=").append(host()).append('\n')
                    .append("javaProcesses=").append(javaProcesses()).append('\n')
                    .append("database=").append(database()).append('\n');
            List<String> logLines = lines(log);
            report.append("stages(first line seen):\n");
            for (String stage : STAGES) {
                String seen = logLines.stream().filter(line -> line.contains(stage)).findFirst()
                        .map(line -> line.substring(0, Math.min(29, line.length()))).orElse("not seen");
                report.append("  ").append(stage).append(": ").append(seen).append('\n');
            }
            report.append("logLines=").append(logLines.size()).append(", last 40 (redacted):\n")
                    .append(redact(String.join("\n", logLines.subList(Math.max(0, logLines.size() - 40), logLines.size())), true))
                    .append('\n');
            write(directory.resolve("report.txt"), report.toString());
            write(directory.resolve("server.log"), cap(redact(String.join("\n", logLines), true), LOG_LIMIT));
            write(directory.resolve("threads.txt"), alive ? cap(redact(threadDump(process.pid()), false), DUMP_LIMIT)
                    : "(child had exited; no thread dump)");
            String stages = STAGES.stream().map(stage -> stage + "=" + (logLines.stream().anyMatch(line -> line.contains(stage))
                    ? "seen" : "no")).collect(Collectors.joining(", "));
            List<String> tail = logLines.subList(Math.max(0, logLines.size() - 12), logLines.size());
            message += "; diagnostics preserved in " + directory + "; stages: " + stages + "; last log lines:\n"
                    + redact(String.join("\n", tail), true);
        } catch (Exception | AssertionError diagnosticFailure) {
            message += "; diagnostics could not be fully preserved: " + diagnosticFailure;
        }
        return new ChildStartFailure(message, directory);
    }

    private static String testFrame() {
        return StackWalker.getInstance().walk(frames -> frames.filter(frame -> frame.getClassName().startsWith("com.axcoaching.backend")
                && frame.getClassName().contains("MysqlTest")).findFirst())
                .map(frame -> frame.getClassName() + "#" + frame.getMethodName()).orElse("unknown");
    }

    private static String host() {
        try {
            var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
            return "freeMemoryMB=" + os.getFreeMemorySize() / (1024 * 1024) + "/" + os.getTotalMemorySize() / (1024 * 1024)
                    + ", systemCpuLoad=" + String.format("%.2f", os.getCpuLoad()) + ", logicalCpus=" + os.getAvailableProcessors();
        } catch (RuntimeException | LinkageError e) {
            return "(unavailable: " + e + ")";
        }
    }

    private static String javaProcesses() {
        List<String> found = new ArrayList<>();
        ProcessHandle.allProcesses().filter(handle -> handle.info().command().map(c -> c.toLowerCase().contains("java")).orElse(false))
                .forEach(handle -> {
                    String args = String.join(" ", handle.info().arguments().orElse(new String[0]));
                    String kind = args.contains("com.axcoaching.backend.BackendApplication") ? "backend-child"
                            : args.contains("GradleDaemon") ? "gradle-daemon" : args.contains("worker") ? "gradle-worker" : "java";
                    found.add(kind + "#" + handle.pid() + "@" + handle.info().startInstant().map(Instant::toString).orElse("?"));
                });
        return found.toString();
    }

    /** Read-only: connection counts of the isolated MySQL and this schema's sessions (own account only). */
    private static String database() {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || user == null || password == null) {
            return "(TEST_DB_* not set)";
        }
        StringBuilder text = new StringBuilder();
        DriverManager.setLoginTimeout(5);
        try (Connection connection = DriverManager.getConnection(url, user, password); Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(5);
            text.append(counts(statement)).append("; sessions=");
            try (ResultSet rows = statement.executeQuery("SELECT id, command, time, state, LEFT(info, 100) FROM "
                    + "information_schema.processlist WHERE db = DATABASE() ORDER BY time DESC")) {
                List<String> sessions = new ArrayList<>();
                while (rows.next()) {
                    sessions.add("{id=" + rows.getLong(1) + ", " + rows.getString(2) + ", " + rows.getLong(3) + "s, state="
                            + rows.getString(4) + ", info=" + rows.getString(5) + "}");
                }
                text.append(sessions.size()).append(' ').append(sessions);
            }
        } catch (Exception e) {
            text.append("(query failed: ").append(e.getClass().getSimpleName()).append(')');
        }
        return redact(text.toString(), true);
    }

    private static String connectionCounts() {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || user == null || password == null) {
            return "TEST_DB_* not set";
        }
        DriverManager.setLoginTimeout(5);
        try (Connection connection = DriverManager.getConnection(url, user, password); Statement statement = connection.createStatement()) {
            return counts(statement);
        } catch (Exception e) {
            return "query failed: " + e.getClass().getSimpleName();
        }
    }

    private static String counts(Statement statement) throws Exception {
        StringBuilder text = new StringBuilder();
        try (ResultSet rows = statement.executeQuery("SHOW GLOBAL STATUS WHERE Variable_name IN ('Threads_connected', "
                + "'Threads_running', 'Max_used_connections', 'Aborted_connects', 'Connection_errors_max_connections')")) {
            while (rows.next()) {
                text.append(rows.getString(1)).append('=').append(rows.getString(2)).append(' ');
            }
        }
        try (ResultSet rows = statement.executeQuery("SHOW VARIABLES LIKE 'max_connections'")) {
            while (rows.next()) {
                text.append(rows.getString(1)).append('=').append(rows.getString(2));
            }
        }
        return text.toString().trim();
    }

    /** {@code jcmd <pid> Thread.print} of the child (the JDK that runs this test), bounded to 15 s. */
    private static String threadDump(long pid) {
        Path jcmd = Path.of(System.getProperty("java.home"), "bin", System.getProperty("os.name").toLowerCase().contains("win") ? "jcmd.exe" : "jcmd");
        if (!Files.exists(jcmd)) {
            return "(jcmd not available)";
        }
        Process dump = null;
        try {
            dump = new ProcessBuilder(jcmd.toString(), Long.toString(pid), "Thread.print").redirectErrorStream(true).start();
            Process running = dump;
            var output = CompletableFuture.supplyAsync(() -> {
                try {
                    return new String(running.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                } catch (IOException e) {
                    return "(read failed: " + e.getMessage() + ")";
                }
            });
            return output.get(15, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            return "(jcmd timed out after 15 s)";
        } catch (Exception e) {
            return "(jcmd failed: " + e + ")";
        } finally {
            if (dump != null && dump.isAlive()) {
                dump.destroyForcibly();
            }
        }
    }

    private static List<String> lines(Path log) {
        try {
            return Files.exists(log) ? Files.readAllLines(log, StandardCharsets.UTF_8) : List.of();
        } catch (IOException | RuntimeException e) {
            try {
                return Arrays.asList(new String(Files.readAllBytes(log), StandardCharsets.ISO_8859_1).split("\r?\n"));
            } catch (IOException | RuntimeException second) {
                return List.of("(log unreadable: " + second.getClass().getSimpleName() + ")");
            }
        }
    }

    /** Exact DB password value always; lines with sensitive keywords too when {@code keywords}. */
    static String redact(String text, boolean keywords) {
        String password = System.getenv("TEST_DB_PASSWORD");
        if (password != null && !password.isBlank()) {
            text = text.replace(password, "[redacted]");
        }
        if (!keywords) {
            return text;
        }
        return Arrays.stream(text.split("\r?\n", -1)).map(line -> SENSITIVE.matcher(line).find()
                ? "[line withheld: sensitive keyword]" : line).collect(Collectors.joining("\n"));
    }

    private static String cap(String text, int limit) {
        return text.length() <= limit ? text : text.substring(0, limit) + "\n[truncated]";
    }

    private static void write(Path file, String text) throws IOException {
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }
}

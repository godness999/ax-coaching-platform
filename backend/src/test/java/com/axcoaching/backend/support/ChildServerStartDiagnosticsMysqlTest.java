package com.axcoaching.backend.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.axcoaching.backend.support.ChildStartDiagnostics.ChildStartFailure;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * W2-3-7A-R1-4-R2: a controlled failed start of a real child server JVM (the application's main classes on the
 * isolated schema, mock provider, no AI call, no change to the product or to the database) must leave its evidence
 * in {@code build/child-start-failures} before the child's own directory is removed, stop only that child, and not
 * write the DB password. Two failures are made on purpose: the readiness limit (shortened to 2 s here only; every
 * real test keeps its 35/45 s) is shorter than the application's start, and an invalid {@code server.port} value
 * ends the application at start-up. Each test removes only the evidence directories it created.
 */
@Tag("mysql")
class ChildServerStartDiagnosticsMysqlTest {
    private static final Pattern PID = Pattern.compile("child=\\S+ pid=(\\d+) port=(\\d+)");
    private final List<Path> created = new ArrayList<>();

    @AfterEach void removeOwnEvidence() throws IOException {
        for (Path directory : created) {
            if (Files.exists(directory)) {
                try (var files = Files.walk(directory)) {
                    files.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
                }
            }
        }
    }

    @Test void aChildThatIsNotReadyInTimeLeavesItsEvidenceAndIsStopped() throws Exception {
        ChildStartFailure first = failure("diag-timeout", Duration.ofSeconds(2), "--ai.worker-enabled=false");
        assertThat(first.getMessage()).contains("child server diag-timeout did not start within 2 s",
                "readiness timeout, process still alive", "diagnostics preserved in", "stages:");
        Path directory = preserved(first, "diag-timeout");
        String report = Files.readString(directory.resolve("report.txt"), StandardCharsets.UTF_8);
        System.out.println("W2-3-7A-R2 controlled timeout report:\n" + report);
        assertThat(report).contains("test=com.axcoaching.backend.support.ChildServerStartDiagnosticsMysqlTest#",
                "reason=readiness timeout, process still alive", "alive=true", "elapsedMs=", "limitS=2",
                "lastReadinessProbe=", "freeMemoryMB=", "javaProcesses=", "Threads_connected=", "max_connections=",
                "stages(first line seen):", "Starting BackendApplication");
        assertThat(Files.readString(directory.resolve("threads.txt"), StandardCharsets.UTF_8))
                .as("thread dump of the still-starting child (jcmd of the same JDK)").contains("Full thread dump");
        assertThat(Files.exists(directory.resolve("server.log"))).isTrue();
        assertNoSecrets(directory);
        assertChildGone(report);
        assertNoChildDirectoryLeft("r13-diag-timeout-");

        ChildStartFailure second = failure("diag-timeout", Duration.ofSeconds(2), "--ai.worker-enabled=false");
        Path other = preserved(second, "diag-timeout");
        assertThat(other).as("a second failure never reuses or overwrites the first evidence").isNotEqualTo(directory);
        assertThat(Files.exists(directory.resolve("report.txt"))).isTrue();
    }

    @Test void aChildThatExitsAtStartUpReportsItsExitCodeAndLog() throws Exception {
        ChildStartFailure failure = failure("diag-exit", Duration.ofSeconds(60), "--ai.worker-enabled=false",
                "--server.port=not-a-port");
        assertThat(failure.getMessage()).contains("child server diag-exit did not start within 60 s", "child exited with code");
        Path directory = preserved(failure, "diag-exit");
        String report = Files.readString(directory.resolve("report.txt"), StandardCharsets.UTF_8);
        System.out.println("W2-3-7A-R2 controlled exit report:\n" + report);
        assertThat(report).contains("reason=child exited with code", "alive=false exitCode=", "limitS=60");
        assertThat(Files.size(directory.resolve("server.log"))).as("the child's own log was kept").isPositive();
        assertThat(Files.readString(directory.resolve("threads.txt"), StandardCharsets.UTF_8)).startsWith("(child had exited");
        assertNoSecrets(directory);
        assertChildGone(report);
        assertNoChildDirectoryLeft("r13-diag-exit-");
    }

    private ChildStartFailure failure(String name, Duration limit, String... settings) {
        Throwable thrown = catchThrowable(() -> ChildServerJvm.start(name, "mock", limit, settings).close());
        assertThat(thrown).as("the start must fail").isInstanceOf(ChildStartFailure.class);
        return (ChildStartFailure) thrown;
    }

    private Path preserved(ChildStartFailure failure, String name) throws IOException {
        Path directory = failure.directory();
        assertThat(directory).isNotNull();
        created.add(directory);
        assertThat(directory.getParent().toRealPath()).isEqualTo(Path.of("build", "child-start-failures").toRealPath());
        assertThat(directory.getFileName().toString()).contains(name);
        assertThat(Files.exists(directory.resolve("report.txt"))).isTrue();
        return directory;
    }

    private static void assertNoSecrets(Path directory) throws IOException {
        String password = System.getenv("TEST_DB_PASSWORD");
        try (var files = Files.list(directory)) {
            for (Path file : files.toList()) {
                String text = Files.readString(file, StandardCharsets.UTF_8);
                if (password != null && password.length() >= 4) {
                    assertThat(text).as(file.getFileName() + " has no DB password").doesNotContain(password);
                }
                assertThat(text).as(file.getFileName() + " has no Authorization header").doesNotContainIgnoringCase("authorization: bearer");
            }
        }
    }

    private static void assertChildGone(String report) throws InterruptedException {
        Matcher matcher = PID.matcher(report);
        assertThat(matcher.find()).isTrue();
        long pid = Long.parseLong(matcher.group(1));
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false) && System.nanoTime() < deadline) {
            Thread.sleep(50);
        }
        assertThat(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)).as("child pid " + pid + " stopped").isFalse();
    }

    private static void assertNoChildDirectoryLeft(String prefix) throws IOException {
        try (var directories = Files.list(Path.of("build", "tmp"))) {
            assertThat(directories.map(path -> path.getFileName().toString()).filter(name -> name.startsWith(prefix)).toList())
                    .as("the failed child's own directory was removed after the evidence was kept").isEmpty();
        }
    }
}

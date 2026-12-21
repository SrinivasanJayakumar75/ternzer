package dev.dp.platform.common;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Thin wrapper over ProcessBuilder: we shell out to the docker/git CLIs instead of embedding SDKs. */
public final class Shell {

    private Shell() {
    }

    public record Result(int exitCode, String output) {
        public boolean ok() {
            return exitCode == 0;
        }
    }

    public static Result run(Duration timeout, String... cmd) {
        return run(Map.of(), timeout, cmd);
    }

    /** Runs a command with extra environment variables layered over the inherited environment. */
    public static Result run(Map<String, String> env, Duration timeout, String... cmd) {
        return run(env, timeout, null, cmd);
    }

    /** Runs a command, optionally feeding {@code input} to its stdin. */
    public static Result run(Map<String, String> env, Duration timeout, String input, String... cmd) {
        try {
            ProcessBuilder builder = new ProcessBuilder(cmd).redirectErrorStream(true);
            if (env != null && !env.isEmpty()) builder.environment().putAll(env);
            Process p = builder.start();
            if (input != null) {
                Thread.ofVirtual().start(() -> {
                    try (var os = p.getOutputStream()) {
                        os.write(input.getBytes(StandardCharsets.UTF_8));
                    } catch (IOException ignored) {
                        // process closed stdin early
                    }
                });
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line).append('\n');
            }
            if (!p.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                throw new IllegalStateException("Timed out after " + timeout + ": " + String.join(" ", cmd));
            }
            return new Result(p.exitValue(), sb.toString().trim());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted running " + String.join(" ", cmd), e);
        }
    }

    public static Result run(String... cmd) {
        return run(Duration.ofMinutes(2), cmd);
    }

    /** Runs a command, streaming merged stdout/stderr into a log file. Returns the exit code. */
    public static int stream(Path workdir, Path logFile, Duration timeout, List<String> cmd) {
        return stream(workdir, logFile, timeout, cmd, cmd);
    }

    /**
     * Same as {@link #stream(Path, Path, Duration, List)} but lets the caller log a redacted
     * command line while still executing the real one (used for authenticated git clones).
     */
    public static int stream(Path workdir, Path logFile, Duration timeout, List<String> cmd,
                             List<String> displayCmd) {
        try {
            Files.createDirectories(logFile.getParent());
            ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
            if (workdir != null) pb.directory(workdir.toFile());
            Process p = pb.start();
            try (BufferedWriter w = Files.newBufferedWriter(logFile, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                 BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                w.write("$ " + String.join(" ", displayCmd));
                w.newLine();
                w.flush();
                String line;
                while ((line = r.readLine()) != null) {
                    w.write(line);
                    w.newLine();
                    w.flush();
                }
                boolean finished = p.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
                if (!finished) {
                    p.destroyForcibly();
                    w.write("!! command timed out after " + timeout);
                    w.newLine();
                    w.flush();
                    return -1;
                }
                return p.exitValue();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted running " + String.join(" ", cmd), e);
        }
    }
}

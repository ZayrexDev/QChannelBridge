package xyz.zcraft.qcb.cli;

import com.google.gson.*;
import xyz.zcraft.qcb.config.CliConfig;
import xyz.zcraft.qcb.exception.ApiException;
import xyz.zcraft.qcb.network.ErrorCode;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public class CliClient implements AutoCloseable {
    private final CliConfig config;
    private final List<String> executable;
    private final Semaphore slots;
    private final Set<Process> processes = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean closed = new AtomicBoolean();

    public CliClient(CliConfig config) {
        this(config, null);
    }

    CliClient(CliConfig config, List<String> executable) {
        this.config = config;
        this.executable = executable == null ? null : List.copyOf(executable);
        this.slots = new Semaphore(config.maxConcurrentProcesses());
    }

    private static boolean failed(JsonElement result) {
        if (!result.isJsonObject()) return false;
        JsonObject object = result.getAsJsonObject();
        if (object.has("success") && object.get("success").isJsonPrimitive()
                && object.get("success").getAsJsonPrimitive().isBoolean()
                && !object.get("success").getAsBoolean()) return true;
        for (String key : List.of("retCode", "retcode", "ret_code")) {
            JsonElement code = object.get(key);
            if (code != null && code.isJsonPrimitive() && !code.getAsString().equals("0")) return true;
        }
        JsonElement data = object.get("data");
        return data != null && data.isJsonObject() && failed(data);
    }

    private static String resolveExecutable(String configured) throws IOException {
        Path requested = Path.of(configured);
        List<Path> directories = new ArrayList<>();
        if (requested.isAbsolute() || requested.getParent() != null) {
            directories.add(requested.toAbsolutePath().getParent());
        } else {
            String path = System.getenv("PATH");
            if (path != null) for (String entry : path.split(File.pathSeparator)) {
                if (!entry.isBlank()) directories.add(Path.of(entry.replace("\"", "")));
            }
        }
        String name = requested.getFileName().toString();
        for (Path directory : directories) {
            Path file = directory.resolve(name);
            boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
            if (Files.isRegularFile(file) && (!windows || name.toLowerCase(Locale.ROOT).endsWith(".exe"))) {
                return file.toAbsolutePath().toString();
            }
            if (Files.isRegularFile(directory.resolve(name + ".exe"))) {
                return directory.resolve(name + ".exe").toAbsolutePath().toString();
            }
            if (name.matches("(?i)tencent-channel-cli(?:\\.(?:cmd|ps1|exe))?")) {
                for (String relative : List.of(
                        "node_modules/tencent-channel-cli-win32-x64/bin/tencent-channel-cli.exe",
                        "node_modules/tencent-channel-cli/node_modules/tencent-channel-cli-win32-x64/bin/tencent-channel-cli.exe")) {
                    Path nativeFile = directory.resolve(relative);
                    if (Files.isRegularFile(nativeFile)) return nativeFile.toAbsolutePath().toString();
                }
            }
        }
        throw new IOException("Native CLI executable not found");
    }

    private static void stop(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        if (process.isAlive()) process.destroyForcibly();
    }

    public JsonElement execute(List<String> arguments, JsonObject input) {
        if (closed.get() || !slots.tryAcquire()) {
            throw new ApiException(ErrorCode.CLI_BUSY, "CLI is busy or shutting down");
        }
        Process process = null;
        try {
            List<String> command = new ArrayList<>(executable == null
                    ? List.of(resolveExecutable(config.executable())) : executable);
            command.addAll(arguments);
            process = new ProcessBuilder(command).start();
            processes.add(process);
            if (closed.get()) throw new ApiException(ErrorCode.CLI_BUSY, "CLI is shutting down");

            Process running = process;
            FutureTask<byte[]> stdout = new FutureTask<>(() -> read(running, running.getInputStream()));
            FutureTask<byte[]> stderr = new FutureTask<>(() -> read(running, running.getErrorStream()));
            FutureTask<Void> stdin = new FutureTask<>(() -> {
                try (OutputStream out = running.getOutputStream()) {
                    out.write(input.toString().getBytes(StandardCharsets.UTF_8));
                }
                return null;
            });
            Thread.startVirtualThread(stdout);
            Thread.startVirtualThread(stderr);
            Thread.startVirtualThread(stdin);

            if (!process.waitFor(config.timeoutSeconds(), TimeUnit.SECONDS)) {
                throw new ApiException(ErrorCode.CLI_TIMEOUT, "CLI timed out; check the result before retrying a write");
            }
            String output = new String(stdout.get(1, TimeUnit.SECONDS), StandardCharsets.UTF_8).strip();
            stderr.get(1, TimeUnit.SECONDS);
            JsonElement result;
            try {
                result = JsonParser.parseString(output);
                if (result.isJsonNull()) throw new JsonSyntaxException("null output");
            } catch (JsonParseException e) {
                throw new ApiException(ErrorCode.CLI_FAILED, "CLI returned empty or invalid JSON (exit " + process.exitValue() + ")");
            }
            if (process.exitValue() != 0 || failed(result)) {
                boolean validation = result.isJsonObject() && result.getAsJsonObject().has("error")
                        && result.getAsJsonObject().get("error").isJsonObject()
                        && new JsonPrimitive("validation").equals(result.getAsJsonObject().getAsJsonObject("error").get("type"));
                throw new ApiException(validation ? ErrorCode.ILLEGAL_ARGUMENT : ErrorCode.CLI_FAILED,
                        validation ? "CLI rejected the request parameters; inspect data.cli."
                                : "CLI operation failed; inspect data.cli. Complete login in the terminal if authorization expired.", result);
            }
            try {
                stdin.get(1, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                if (!(e.getCause() instanceof IOException)) {
                    throw e;
                }
            }
            return result;
        } catch (IOException e) {
            throw new ApiException(ErrorCode.CLI_UNAVAILABLE, "Cannot start CLI; check cli.executable and install tencent-channel-cli-win32-x64");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(ErrorCode.CLI_FAILED, "CLI request interrupted; check the result before retrying a write");
        } catch (ExecutionException | TimeoutException e) {
            throw new ApiException(ErrorCode.CLI_FAILED, "Cannot read CLI output; output may exceed cli.maxOutputBytes");
        } finally {
            if (process != null) {
                stop(process);
                processes.remove(process);
            }
            slots.release();
        }
    }

    private byte[] read(Process process, InputStream stream) throws IOException {
        try (stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int size;
            while ((size = stream.read(buffer)) != -1) {
                if (size > config.maxOutputBytes() - out.size()) {
                    stop(process);
                    throw new IOException("CLI output limit exceeded");
                }
                out.write(buffer, 0, size);
            }
            return out.toByteArray();
        }
    }

    @Override
    public void close() {
        closed.set(true);
        processes.forEach(CliClient::stop);
    }
}

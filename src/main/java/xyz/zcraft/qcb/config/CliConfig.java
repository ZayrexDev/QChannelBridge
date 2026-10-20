package xyz.zcraft.qcb.config;

public record CliConfig(
        String executable,
        Integer timeoutSeconds,
        Integer maxOutputBytes,
        Integer maxConcurrentProcesses
) {
    public CliConfig {
        if (executable == null || executable.isBlank()) executable = "tencent-channel-cli";
        if (timeoutSeconds == null || timeoutSeconds == 0) timeoutSeconds = 60;
        if (maxOutputBytes == null || maxOutputBytes == 0) maxOutputBytes = 8 * 1024 * 1024;
        if (maxConcurrentProcesses == null || maxConcurrentProcesses == 0) maxConcurrentProcesses = 4;
        if (timeoutSeconds < 1 || maxOutputBytes < 1024 || maxConcurrentProcesses < 1) {
            throw new IllegalArgumentException("CLI limits must be positive; maxOutputBytes must be at least 1024");
        }
    }
}

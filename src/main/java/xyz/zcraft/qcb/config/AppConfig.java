package xyz.zcraft.qcb.config;

public record AppConfig(
        QcbConfig qcb,
        WebserverConfig webserver,
        CliConfig cli
) {
    public AppConfig {
        if (qcb == null || webserver == null) {
            throw new IllegalArgumentException("qcb and webserver configuration are required");
        }
        if (cli == null) cli = new CliConfig(null, 0, 0, 0);
    }
}

package xyz.zcraft.qcb;

import lombok.Getter;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.core.config.Configurator;
import xyz.zcraft.qcb.config.AppConfig;
import xyz.zcraft.qcb.config.ConfigLoader;
import xyz.zcraft.qcb.runtime.QcbApplication;

import java.io.IOException;

public class QChannelBridge {
    private static final Logger LOG = LogManager.getLogger(QChannelBridge.class);

    @Getter
    private static AppConfig conf;

    public static boolean loadConfig() {
        if (!ConfigLoader.configExists()) {
            LOG.warn("Config file does not exist, copying default config. Please check it before restarting.");
            try {
                ConfigLoader.copyDefaultConfig();
            } catch (IOException e) {
                LOG.error("Failed to copy default config", e);
            }
            return false;
        }

        try {
            conf = ConfigLoader.loadConfig();
        } catch (RuntimeException e) {
            LOG.error("Invalid configuration. Please check config.yml.", e);
            System.exit(1);
            return false;
        }
        return true;
    }

    static void main() {
        LOG.info("Loading configuration...");

        if (!loadConfig()) {
            return;
        }

        if (conf.qcb().debugMode()) {
            Configurator.setRootLevel(Level.DEBUG);
            LOG.warn("Debug mode is enabled. Disable it in production.");
        }

        try (QcbApplication app = new QcbApplication(conf)) {
            Thread shutdownHook = new Thread(app::close, "qcb-shutdown");
            Runtime.getRuntime().addShutdownHook(shutdownHook);
            try {
                app.run();
            } finally {
                try {
                    Runtime.getRuntime().removeShutdownHook(shutdownHook);
                } catch (IllegalStateException ignored) {
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOG.info("QCB shutdown requested");
        } catch (IOException | RuntimeException e) {
            LOG.error("Failed to run QCB", e);
            System.exit(1);
        }
    }
}

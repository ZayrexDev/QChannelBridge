package xyz.zcraft.qcb.runtime;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import xyz.zcraft.qcb.config.AppConfig;
import xyz.zcraft.qcb.network.WebServer;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

public class QcbApplication implements AutoCloseable {
    private static final Logger LOG = LogManager.getLogger(QcbApplication.class);
    private final AppConfig config;
    private final CountDownLatch stopSignal = new CountDownLatch(1);
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile WebServer server;
    private volatile Thread runner;

    public QcbApplication(AppConfig config) {
        this.config = config;
    }

    public void run() throws IOException, InterruptedException {
        runner = Thread.currentThread();
        if (stopSignal.getCount() == 0) return;
        WebServer created = new WebServer(config);
        server = created;
        created.start();
        LOG.info("QCB is ready");
        stopSignal.await();
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            stopSignal.countDown();
            WebServer current = server;
            if (current != null) current.close();
        }
    }
}

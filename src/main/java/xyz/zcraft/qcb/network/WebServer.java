package xyz.zcraft.qcb.network;

import com.google.gson.JsonObject;
import io.javalin.Javalin;
import io.javalin.http.HttpResponseException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.jetty.util.thread.QueuedThreadPool;
import xyz.zcraft.qcb.cli.CliClient;
import xyz.zcraft.qcb.config.AppConfig;
import xyz.zcraft.qcb.exception.ApiException;

import java.io.Closeable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public class WebServer implements Closeable {
    private static final Logger LOG = LogManager.getLogger(WebServer.class);

    private final AppConfig conf;
    private final Javalin app;
    private final CliClient cli;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicLong requests = new AtomicLong();
    private final AtomicLong failures = new AtomicLong();

    public WebServer(AppConfig conf) {
        this(conf, new CliClient(conf.cli()));
    }

    public WebServer(AppConfig conf, CliClient cli) {
        this.conf = conf;
        this.cli = cli;

        app = Javalin.create(cfg -> {
            final QueuedThreadPool threadPool = new QueuedThreadPool(
                    Math.max(8, conf.webserver().maxThreads() + 3),
                    Math.max(2, conf.webserver().minThreads()),
                    Math.max(1000, conf.webserver().idleTimeout())
            );
            threadPool.setName("ServPool");
            cfg.jetty.threadPool = threadPool;

            cfg.routes.beforeMatched(ctx -> {
                final String token = conf.qcb().token();
                if (token != null && !token.isBlank()) {
                    final String header = ctx.header("Authorization");
                    final String expected = "Bearer " + token;
                    if (header == null || !MessageDigest.isEqual(
                            header.getBytes(StandardCharsets.UTF_8),
                            expected.getBytes(StandardCharsets.UTF_8))) {
                        throw new ApiException(ErrorCode.UNAUTHORIZED);
                    }
                }
            });

            cfg.routes.before(ctx -> {
                requests.incrementAndGet();
                LOG.debug("{} {}", ctx.method(), ctx.path());
            });

            ChannelRoutes.register(cfg, cli);

            cfg.routes
                    .exception(ApiException.class, (e, ctx) -> {
                        failures.incrementAndGet();

                        JsonObject data = e.getErrorCode().toJson();
                        if (e.getDetails() != null) data.add("cli", e.getDetails());
                        int status = "body".equalsIgnoreCase(ctx.header("X-Error-Mode"))
                                && e.getErrorCode() != ErrorCode.UNAUTHORIZED ? 200 : e.getErrorCode().getHttpCode();
                        ctx.status(status).contentType("application/json")
                                .result(new Response(false, e.getMessage(), data).toString());

                        if (e.getWrappedException() != null) {
                            LOG.error("API error: {} {}", ctx.method(), ctx.path(), e.getWrappedException());
                        } else {
                            LOG.debug("API error: {} {} {}", ctx.method(), ctx.path(), e.getErrorCode());
                        }
                    })
                    .exception(HttpResponseException.class, (e, ctx) -> {
                        JsonObject data = new JsonObject();
                        data.addProperty("httpStatus", e.getStatus());
                        ctx.status(e.getStatus()).contentType("application/json")
                                .result(new Response(false, e.getMessage(), data).toString());
                    })
                    .exception(Exception.class, (e, ctx) -> {
                        failures.incrementAndGet();
                        ctx.status(500).contentType("application/json").result(Response.error("Internal server error", ErrorCode.FETCH_FAILED).toString());
                        LOG.error("Request failed: {} {}", ctx.method(), ctx.path(), e);
                    });
        });
    }

    public void start() {
        app.start(conf.webserver().port());
        LOG.info("Started web server on port {}", app.port());
    }

    public int port() {
        return app.port();
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            cli.close();
            app.stop();
        }
    }
}

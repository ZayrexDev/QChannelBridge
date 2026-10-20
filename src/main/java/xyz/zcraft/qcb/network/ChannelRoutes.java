package xyz.zcraft.qcb.network;

import com.google.gson.*;
import io.javalin.config.JavalinConfig;
import io.javalin.http.Context;
import io.javalin.http.HandlerType;
import io.javalin.router.Endpoint;
import xyz.zcraft.qcb.cli.CliClient;
import xyz.zcraft.qcb.exception.ApiException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Add one entry here to expose another CLI operation and include it in /api/operations.
 */
public final class ChannelRoutes {
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    private static final List<Operation> OPERATIONS = List.of(
            op("GET", "/guilds", "manage.get-my-join-guild-info"),
            op("POST", "/guilds", "manage.create-theme-private-guild"),
            op("GET", "/guilds/search", "manage.search-guild-content"),
            op("GET", "/shares/resolve", "manage.get-share-info"),
            op("GET", "/users/{tiny_id}", "manage.get-user-info"),
            op("GET", "/guilds/{guild_id}", "manage.get-guild-info"),
            op("PATCH", "/guilds/{guild_id}", "manage.update-guild-info"),
            op("PUT", "/guilds/{guild_id}/avatar", "manage.upload-guild-avatar"),
            op("PUT", "/guilds/{guild_id}/number", "manage.modify-guild-number"),
            op("GET", "/guilds/{guild_id}/share-url", "manage.get-guild-share-url"),
            op("GET", "/guilds/{guild_id}/join-settings", "manage.get-join-guild-setting"),
            op("PUT", "/guilds/{guild_id}/join-settings", "manage.update-join-guild-setting"),
            op("POST", "/guilds/{guild_id}/membership", "manage.join-guild"),
            op("DELETE", "/guilds/{guild_id}/membership", "manage.leave-guild"),
            op("GET", "/guilds/{guild_id}/members", "manage.get-guild-member-list"),
            op("GET", "/guilds/{guild_id}/members/search", "manage.guild-member-search"),
            op("GET", "/guilds/{guild_id}/members/{tiny_id}", "manage.get-user-info"),
            op("PUT", "/guilds/{guild_id}/members/{tiny_id}/mute", "manage.modify-member-shut-up"),
            op("DELETE", "/guilds/{guild_id}/members/{tiny_id}", "manage.kick-guild-member"),
            op("POST", "/guilds/{guild_id}/admins", "manage.add-admin"),
            op("DELETE", "/guilds/{guild_id}/admins", "manage.remove-admin"),
            op("GET", "/guilds/{guild_id}/channels", "manage.get-guild-channel-list"),
            op("POST", "/guilds/{guild_id}/channels", "manage.create-channel"),
            op("PATCH", "/guilds/{guild_id}/channels/{channel_id}", "manage.modify-channel"),
            op("DELETE", "/guilds/{guild_id}/channels/{channel_id}", "manage.delete-channel"),
            op("POST", "/guilds/{guild_id}/roles", "manage.create-guild-role-group"),
            op("PATCH", "/guilds/{guild_id}/roles/{role_id}", "manage.modify-guild-role-group"),
            op("POST", "/guilds/{guild_id}/roles/{role_id}/members", "manage.add-role-members"),
            op("DELETE", "/guilds/{guild_id}/roles/{role_id}/members", "manage.remove-role-members"),
            op("POST", "/direct-messages", "manage.push-group-dm-msg"),
            op("GET", "/guilds/{guild_id}/feeds", "feed.get-guild-feeds"),
            op("GET", "/guilds/{guild_id}/feeds/search", "feed.search-guild-feeds"),
            op("GET", "/guilds/{guild_id}/channels/{channel_id}/feeds", "feed.get-channel-timeline-feeds"),
            op("POST", "/guilds/{guild_id}/channels/{channel_id}/feeds", "feed.publish-feed"),
            op("POST", "/feeds", "feed.publish-feed"),
            op("GET", "/feeds/{feed_id}", "feed.get-feed-detail"),
            op("PATCH", "/feeds/{feed_id}", "feed.alter-feed"),
            op("DELETE", "/feeds/{feed_id}", "feed.del-feed"),
            op("GET", "/feeds/{feed_id}/share-url", "feed.get-feed-share-url"),
            op("POST", "/feeds/{feed_id}/move", "feed.move-feed"),
            op("GET", "/feeds/{feed_id}/comments", "feed.get-feed-comments"),
            new Operation("POST", "/feeds/{feed_id}/comments", "feed.do-comment", "{\"comment_type\":1}"),
            new Operation("DELETE", "/feeds/{feed_id}/comments/{comment_id}", "feed.do-comment", "{\"comment_type\":0}"),
            op("GET", "/feeds/{feed_id}/comments/{comment_id}/replies", "feed.get-next-page-replies"),
            new Operation("POST", "/feeds/{feed_id}/comments/{comment_id}/replies", "feed.do-reply", "{\"reply_type\":1}"),
            new Operation("DELETE", "/feeds/{feed_id}/comments/{comment_id}/replies/{reply_id}", "feed.do-reply", "{\"reply_type\":0}"),
            op("PUT", "/feeds/{feed_id}/like", "feed.do-feed-prefer"),
            op("PUT", "/feeds/{feed_id}/comments/{comment_id}/like", "feed.do-like"),
            op("PUT", "/feeds/{feed_id}/essence", "feed.set-feed-essence"),
            op("PUT", "/feeds/{feed_id}/pin", "feed.top-feed"),
            op("POST", "/feeds/{feed_id}/essence-notification", "feed.push-essence-feed"),
            op("GET", "/notices/interactions", "feed.get-notices"),
            op("GET", "/notices/status", "manage.notices-status"),
            op("GET", "/notices/recent", "manage.get-recent-notices"),
            op("POST", "/notices/check", "manage.check-notices"),
            op("POST", "/notices/decisions", "manage.deal-notice")
    );
    private static final Set<String> COMMANDS = new LinkedHashSet<>();
    private static final Set<String> HIGH_RISK = Set.of(
            "feed.del-feed", "manage.kick-guild-member", "manage.modify-member-shut-up",
            "manage.delete-channel", "manage.remove-admin", "manage.leave-guild", "manage.remove-role-members");

    static {
        OPERATIONS.forEach(operation -> COMMANDS.add(operation.command()));
    }

    private ChannelRoutes() {
    }

    private static Operation op(String method, String path, String command) {
        return new Operation(method, path, command, "{}");
    }

    public static void register(JavalinConfig config, CliClient cli) {
        config.routes.get("/api/operations", ctx -> {
            JsonArray operations = new JsonArray();
            for (Operation operation : OPERATIONS) {
                JsonObject item = new JsonObject();
                item.addProperty("method", operation.method());
                item.addProperty("path", "/api" + operation.path());
                item.addProperty("command", operation.command());
                item.add("fixedParameters", JsonParser.parseString(operation.defaults()));
                item.addProperty("requiresConfirmation", HIGH_RISK.contains(operation.command()) || operation.method().equals("DELETE"));
                operations.add(item);
            }
            respond(ctx, operations);
        });
        config.routes.get("/api/commands/{domain}/{action}/schema", ctx -> {
            String command = command(ctx);
            respond(ctx, cli.execute(List.of("schema", command), new JsonObject()));
        });
        // Exact allowlist: no login, logout, shell commands, daemon or arbitrary CLI flags.
        config.routes.post("/api/commands/{domain}/{action}", ctx -> invoke(ctx, cli, command(ctx), "{}"));
        config.routes.get("/api/cli/version", ctx -> respond(ctx, cli.execute(List.of("version", "--json"), new JsonObject())));
        for (Operation operation : OPERATIONS) {
            config.routes.addEndpoint(new Endpoint(HandlerType.findOrCreate(operation.method()), "/api" + operation.path(),
                    ctx -> invoke(ctx, cli, operation.command(), operation.defaults())));
        }
    }

    private static String command(Context ctx) {
        String command = ctx.pathParam("domain") + "." + ctx.pathParam("action");
        if (!COMMANDS.contains(command)) throw new ApiException(ErrorCode.NOT_FOUND, "Unsupported CLI operation");
        return command;
    }

    private static void invoke(Context ctx, CliClient cli, String command, String defaults) {
        JsonObject input = parameters(ctx);
        // Resource identifiers and route semantics always win over body/query parameters.
        ctx.pathParamMap().forEach((key, value) -> {
            if (!key.equals("domain") && !key.equals("action")) input.addProperty(key, value);
        });
        JsonParser.parseString(defaults).getAsJsonObject().entrySet().forEach(entry -> input.add(entry.getKey(), entry.getValue()));
        if (command.equals("feed.get-guild-feeds") && !input.has("get_type")) input.addProperty("get_type", 2);
        if (command.equals("manage.delete-channel") && ctx.pathParamMap().containsKey("channel_id")) {
            JsonArray ids = new JsonArray();
            ids.add(input.remove("channel_id"));
            input.add("channel_ids", ids);
        }
        boolean dryRun = option(ctx, "dryRun");
        boolean confirm = option(ctx, "confirm");
        boolean highRisk = HIGH_RISK.contains(command)
                || (command.equals("feed.publish-feed") && (missingId(input, "guild_id") || missingId(input, "channel_id")))
                || (command.equals("feed.do-comment") && deletes(input, "comment_type"))
                || (command.equals("feed.do-reply") && deletes(input, "reply_type"));
        if (highRisk && !confirm && !dryRun) {
            throw new ApiException(ErrorCode.ILLEGAL_ARGUMENT, "This operation requires ?confirm=true (or ?dryRun=true to preview)");
        }
        List<String> arguments = new ArrayList<>(List.of(command.split("\\.")));
        arguments.add("--json");
        if (dryRun) arguments.add("--dry-run");
        if (confirm && highRisk) arguments.add("--yes");
        respond(ctx, cli.execute(arguments, input));
    }

    private static boolean missingId(JsonObject input, String key) {
        JsonElement value = input.get(key);
        return value == null || value.isJsonNull() || (value.isJsonPrimitive()
                && (value.getAsString().isBlank() || value.getAsString().equals("0")));
    }

    private static boolean deletes(JsonObject input, String key) {
        JsonElement value = input.get(key);
        if (value == null) return false;
        if (!value.isJsonPrimitive()) throw new ApiException(ErrorCode.ILLEGAL_ARGUMENT, key + " must be 0, 1 or 2");
        String type = value.getAsString();
        if (!Set.of("0", "1", "2").contains(type))
            throw new ApiException(ErrorCode.ILLEGAL_ARGUMENT, key + " must be 0, 1 or 2");
        return !type.equals("1");
    }

    private static JsonObject parameters(Context ctx) {
        JsonObject input = new JsonObject();
        ctx.queryParamMap().forEach((key, values) -> {
            if (key.equals("confirm") || key.equals("dryRun")) return;
            if (values.size() != 1)
                throw new ApiException(ErrorCode.ILLEGAL_ARGUMENT, "Use a JSON array for repeated parameters: " + key);
            String value = values.getFirst();
            try {
                // Plain values stay strings, preserving 64-bit IDs and opaque pagination tokens.
                input.add(key, value.startsWith("[") || value.startsWith("{")
                        ? JSON.fromJson(value, JsonElement.class) : new JsonPrimitive(value));
            } catch (JsonParseException e) {
                throw new ApiException(ErrorCode.ILLEGAL_ARGUMENT, "Invalid JSON query parameter: " + key);
            }
        });
        if (!ctx.body().isBlank()) {
            try {
                JsonElement body = JSON.fromJson(ctx.body(), JsonElement.class);
                if (body == null || !body.isJsonObject()) throw new JsonSyntaxException("Expected object");
                body.getAsJsonObject().entrySet().forEach(entry -> input.add(entry.getKey(), entry.getValue()));
            } catch (JsonParseException e) {
                throw new ApiException(ErrorCode.ILLEGAL_ARGUMENT, "Request body must be a JSON object");
            }
        }
        for (String key : input.keySet()) {
            if (!key.matches("[a-z][a-z0-9_]*")) {
                throw new ApiException(ErrorCode.ILLEGAL_ARGUMENT, "Use snake_case CLI parameter names; internal parameters are forbidden");
            }
        }
        return input;
    }

    private static boolean option(Context ctx, String key) {
        String value = ctx.queryParam(key);
        if (value == null) return false;
        if (!value.equals("true") && !value.equals("false"))
            throw new ApiException(ErrorCode.ILLEGAL_ARGUMENT, key + " must be true or false");
        return Boolean.parseBoolean(value);
    }

    private static void respond(Context ctx, JsonElement data) {
        ctx.contentType("application/json").result(new Response(true, "OK", data).toString());
    }

    private record Operation(String method, String path, String command, String defaults) {
    }
}

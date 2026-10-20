package xyz.zcraft.qcb.network;

import com.google.gson.JsonObject;
import lombok.Getter;

@Getter
public enum ErrorCode {
    NOT_FOUND(1001),

    ILLEGAL_ARGUMENT(2001),
    UNAUTHORIZED(2002),

    FETCH_FAILED(3000),
    CLI_UNAVAILABLE(3001),
    CLI_FAILED(3002),
    CLI_TIMEOUT(3003),
    CLI_BUSY(3004);

    private final int code;

    ErrorCode(int i) {
        this.code = i;
    }

    public JsonObject toJson() {
        final JsonObject jsonObject = new JsonObject();
        jsonObject.addProperty("code", code);
        jsonObject.addProperty("httpStatus", getHttpCode());
        return jsonObject;
    }

    public int getHttpCode() {
        return switch (this) {
            case NOT_FOUND -> 404;
            case UNAUTHORIZED -> 401;
            case ILLEGAL_ARGUMENT -> 400;
            case CLI_UNAVAILABLE, CLI_BUSY -> 503;
            case CLI_FAILED -> 502;
            case CLI_TIMEOUT -> 504;
            default -> 500;
        };
    }
}

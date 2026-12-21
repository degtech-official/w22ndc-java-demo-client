package dev.w22ndc.demo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** Client for the public W22NDC HTTP API v2. Calls are synchronous. */
public final class W22ndcClient {
    public static final String DEFAULT_SERVER = "https://w22ndc.sknt.ru";
    public static final String VERSION = Objects.requireNonNullElse(
        W22ndcClient.class.getPackage().getImplementationVersion(), "dev");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final URI origin;

    public record Room(UUID gameId, String token, String roomCode, String observationCode,
                       String mode, String mission, String team, String role, String controlCode) {
        public Room(UUID gameId, String token, String roomCode, String observationCode, String mode, String mission, String team, String role) {
            this(gameId,token,roomCode,observationCode,mode,mission,team,role,"");
        }
        static Room parse(JsonNode value) throws IOException {
            try {
                var id = UUID.fromString(value.path("gameId").asText());
                var token = value.path("token").textValue();
                if (token == null || !token.matches("[A-Za-z0-9._~+/=-]{1,512}")) throw new IllegalArgumentException();
                return new Room(id, token, value.path("roomCode").asText(""), value.path("observationCode").asText(""),
                    value.path("mode").asText(), value.path("mission").asText(), value.path("team").asText(""),
                    value.path("role").asText(), value.path("controlCode").asText(""));
            } catch (IllegalArgumentException ex) {
                throw new IOException("Сервер не вернул данные для подключения.");
            }
        }

        @Override public String toString() { return "Room[gameId=" + gameId + ", mission=" + mission + ", role=" + role + "]"; }
    }

    public static final class ApiError extends IOException {
        private final int status;
        private final String code;

        ApiError(int status, String code) {
            super("HTTP " + status + (code.isEmpty() ? "" : " · " + code));
            this.status = status;
            this.code = code;
        }

        public int status() { return status; }
        public String code() { return code; }
    }

    public W22ndcClient() { this(DEFAULT_SERVER); }

    public W22ndcClient(String address) {
        var uri = URI.create(address.strip());
        var scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!List.of("http", "https").contains(scheme) || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getFragment() != null || uri.getQuery() != null || uri.getPort() == 0 || uri.getPort() > 65535
                || !List.of("", "/").contains(uri.getPath())) {
            throw new IllegalArgumentException("Expected the HTTP(S) origin of the game server.");
        }
        origin = URI.create(scheme + "://" + uri.getRawAuthority());
    }

    public JsonNode version() throws IOException, InterruptedException { return get("version", null); }
    public URI server() { return origin; }
    public JsonNode publicRooms() throws IOException, InterruptedException { return get("public/rooms", null); }

    public JsonNode economy() throws IOException, InterruptedException { return get("public/ffa/economy", null); }
    public JsonNode roomMaps() throws IOException, InterruptedException { return get("public/maps", null); }

    public Room createCampaign(String mission, String roomName, String playerName) throws IOException, InterruptedException {
        var body=object().put("mode","campaign").put("roomName",roomName).put("playerName",playerName);
        body.putObject("campaign").put("mission",mission);
        return Room.parse(post("games",null,body));
    }

    public Room createMatch(String mode, boolean listed, boolean debug, String roomName, String playerName) throws IOException, InterruptedException {
        var body=object().put("mode",mode).put("publicRoom",listed).put("debug",debug);
        return Room.parse(post("games",null,body.put("roomName",roomName).put("playerName",playerName)));
    }

    public void ready(Room room,boolean value) throws IOException,InterruptedException {
        post("rooms/setup",room,object().put("ready",value));
    }

    public void position(Room room,int number) throws IOException,InterruptedException {
        post("rooms/setup",room,object().put("position",number));
    }

    public void rename(Room room,String name) throws IOException,InterruptedException {
        post("rooms/setup",room,object().put("roomName",name));
    }

    public Room createCampaign(String mission) throws IOException, InterruptedException {
        var body = object().put("mode", "campaign");
        body.putObject("campaign").put("mission", mission);
        return Room.parse(post("games", null, body));
    }

    public Room createMatch(String mode, boolean publicRoom, boolean debug) throws IOException, InterruptedException {
        return Room.parse(post("games", null, object().put("mode", mode).put("publicRoom", publicRoom).put("debug", debug)));
    }

    /** Reuse requestId when retrying the same join after a connection error. */
    public Room joinRoom(String code, UUID requestId) throws IOException, InterruptedException {
        return joinRoom(code, requestId, null);
    }

    public Room joinRoom(String code, UUID requestId, String playerName) throws IOException, InterruptedException {
        var data = object().put("roomCode", code.strip()).put("requestId", requestId.toString());
        if (playerName != null) data.put("playerName", playerName);
        return Room.parse(post("rooms/join", null, data));
    }

    public Room joinMatch(UUID gameId, UUID requestId) throws IOException, InterruptedException {
        return joinMatch(gameId, requestId, null);
    }

    public Room joinMatch(UUID gameId, UUID requestId, String playerName) throws IOException, InterruptedException {
        var data = object().put("requestId", requestId.toString());
        if (playerName != null) data.put("playerName", playerName);
        return Room.parse(post("games/" + gameId + "/join", null, data));
    }

    public JsonNode session(Room room) throws IOException, InterruptedException { return get("session", room); }
    public JsonNode slots(Room room) throws IOException, InterruptedException { return get("rooms/slots", room); }
    public void startMatch(Room room) throws IOException, InterruptedException { post("rooms/start", room, null); }

    public Room changeTeam(Room room, String team) throws IOException, InterruptedException {
        return Room.parse(post("rooms/team", room, object().put("team", team)));
    }

    public Room handoff(Room room) throws IOException, InterruptedException {
        return Room.parse(post("rooms/handoff", room, null));
    }

    public void leaveRoom(Room room) throws IOException, InterruptedException {
        if (!"OBSERVER".equals(room.role())) delete("rooms/membership", room);
    }

    public JsonNode voteSurrender(Room room, boolean agree) throws IOException, InterruptedException {
        return post("rooms/surrender", room, object().put("agree", agree));
    }

    public JsonNode advanceCampaign(Room room, String fromMission) throws IOException, InterruptedException {
        return post("campaign/advance", room, object().put("fromMission", fromMission));
    }

    public JsonNode locators(Room room) throws IOException, InterruptedException { return get("locators", room); }

    public JsonNode observations(Room room, boolean compact) throws IOException, InterruptedException {
        return get("locators/observations" + (compact ? "?compact=true" : ""), room);
    }

    public JsonNode observe(Room room, String locatorId) throws IOException, InterruptedException {
        return get("locators/" + segment(locatorId), room);
    }

    public JsonNode report(Room room, String locatorId) throws IOException, InterruptedException {
        return post("locators/" + segment(locatorId) + "/report", room, null);
    }

    public long move(Room room, String unitId, double x, double y, Double z) throws IOException, InterruptedException {
        var order = object().put("type", "GO");
        var target = order.putObject("target").put("x", x).put("y", y);
        if (z != null) target.put("z", z);
        return sendOrder(room, unitId, order);
    }

    public long sendOrder(Room room, String unitId, ObjectNode order) throws IOException, InterruptedException {
        return receipt(post(ordersPath(unitId), room, order));
    }

    public JsonNode orderResult(Room room, long orderId) throws IOException, InterruptedException {
        return get("orders/" + orderId, room);
    }

    /** Static terrain. Use current locator views for live contacts. */
    public JsonNode field(Room room) throws IOException, InterruptedException { return get("field", room); }

    /** Pass a friendly unit ID or "workshop" for the assembly queue. */
    public JsonNode queue(Room room, String unitId) throws IOException, InterruptedException {
        return get("units/" + segment(unitId) + "/queue", room);
    }

    private void editQueue(Room room, String unitId, ObjectNode edit) throws IOException, InterruptedException {
        post("units/" + segment(unitId) + "/queue", room, edit);
    }

    public void removeOrder(Room room, String unitId, long orderId) throws IOException, InterruptedException {
        editQueue(room, unitId, object().put("action", "REMOVE").put("orderId", orderId));
    }

    public void swapOrders(Room room, String unitId, long orderId, long otherId) throws IOException, InterruptedException {
        editQueue(room, unitId, object().put("action", "SWAP").put("orderId", orderId).put("otherId", otherId));
    }

    public void clearQueue(Room room, String unitId) throws IOException, InterruptedException {
        editQueue(room, unitId, object().put("action", "CLEAR"));
    }

    public void cancelOrders(Room room, String unitId) throws IOException, InterruptedException {
        delete(ordersPath(unitId), room);
    }

    public long workshopAction(Room room, ObjectNode action) throws IOException, InterruptedException {
        return receipt(post("workshop/actions", room, action));
    }

    public void cancelWorkshop(Room room,long orderId) throws IOException, InterruptedException {
        if(orderId<=0) throw new IllegalArgumentException("Expected a positive receipt");
        delete("workshop/actions/"+orderId,room);
    }

    public static ObjectNode object() { return JSON.createObjectNode(); }

    private static long receipt(JsonNode response) throws IOException {
        long id = response.path("orderId").asLong();
        if (id <= 0) throw new IOException("Сервер не вернул номер приказа.");
        return id;
    }

    private static String ordersPath(String unitId) { return "units/" + segment(unitId) + "/orders"; }

    private static String segment(String value) {
        if (value.isBlank() || ".".equals(value) || "..".equals(value)) throw new IllegalArgumentException("Invalid unit id");
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private JsonNode get(String path, Room room) throws IOException, InterruptedException {
        return call("GET", path, room, null);
    }

    private JsonNode post(String path, Room room, JsonNode body) throws IOException, InterruptedException {
        return call("POST", path, room, body);
    }

    private void delete(String path, Room room) throws IOException, InterruptedException {
        call("DELETE", path, room, null);
    }

    private HttpRequest.Builder request(String path, Room room) {
        var request = HttpRequest.newBuilder(origin.resolve("/api/v2/" + path))
            .timeout(Duration.ofSeconds(8)).header("Accept", "application/json")
            .header("User-Agent", "W22NDC-Java/" + VERSION);
        if (room != null) {
            request.header("X-Game-Id", room.gameId().toString()).header("Authorization", "Bearer " + room.token());
        }
        return request;
    }

    private JsonNode call(String method, String path, Room room, JsonNode payload) throws IOException, InterruptedException {
        var request = request(path, room);
        var body = HttpRequest.BodyPublishers.noBody();
        if (payload != null) {
            request.header("Content-Type", "application/json");
            body = HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(payload));
        }
        var intent = request.method(method, body).build();
        var response = HTTP.send(intent, HttpResponse.BodyHandlers.ofString());
        for (int retry = 0; retry < 2 && response.statusCode() == 429 && path.startsWith("units/") && path.endsWith("/orders"); retry++) {
            var detail = JSON.readTree(response.body());
            if (detail == null || !"ORDER_RATE_LIMIT".equals(detail.path("error").asText())) break;
            int wait = detail.path("retryAfterMs").asInt(-1);
            if (wait < 1 || wait > 1000) break;
            Thread.sleep(wait);
            response = HTTP.send(intent, HttpResponse.BodyHandlers.ofString());
        }
        if (response.statusCode() >= 200 && response.statusCode() < 300) {
            return response.body().isBlank() ? object() : JSON.readTree(response.body());
        }
        throw apiError(response.statusCode(), response.body());
    }

    private static ApiError apiError(int status, String body) {
        String code = "";
        try {
            var detail = JSON.readTree(body);
            if (detail != null) {
                var error = detail.path("error").asText();
                if (error.matches("[A-Z_]{1,80}")) code = error;
            }
        } catch (IOException ignored) { }
        return new ApiError(status, code);
    }
}

package dev.w22ndc.demo;

import com.sun.net.httpserver.*;
import com.fasterxml.jackson.databind.*;
import dev.w22ndc.demo.campaign.*;
import dev.w22ndc.demo.dto.Observation;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class GameClientTest {
    private static final UUID ID = UUID.randomUUID();
    private final ObjectMapper json = new ObjectMapper();
    private HttpServer server;
    private GameClient client;
    private final List<String> calls = new ArrayList<>();
    private JsonNode order, join;
    private int polls;
    private boolean throttleFirstOrder;
    private String phase = "RUNNING";
    private String mission = "recon";

    @BeforeEach void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(),0),0);
        server.createContext("/api/v2/", this::handle);
        server.start();
        client = new GameClient("http://localhost:"+server.getAddress().getPort());
    }
    @AfterEach void stop() { server.stop(0); }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath().substring("/api/v2/".length());
            calls.add(path);
            int status = 200;
            String response;
            if (path.equals("rooms/join") || path.equals("games")) {
                join = json.readTree(exchange.getRequestBody());
                response = """
                    {"gameId":"%s","token":"test-only","role":"PLAYER","roomCode":"EXAMPLE2","observationCode":"EXAMPLE3"}
                    """.formatted(ID);
            } else if (!("Bearer test-only".equals(exchange.getRequestHeaders().getFirst("Authorization")) &&
                        ID.toString().equals(exchange.getRequestHeaders().getFirst("X-Game-Id")))) {
                response = "{}"; status=401;
            } else switch (path) {
                case "session" -> response = """
                    {"gameId":"%s","mode":"campaign","phase":"%s","objectives":[{"id":"%s","phase":"%s"}]}
                    """.formatted(ID,phase,mission,phase);
                case "locators" -> response = "{\"locators\":[\"relay\"]}";
            case "locators/relay", "locators/remote" -> {
                    String crew = path.endsWith("remote") ? """
                        ,{"id":"carrier","locator":false,"orders":["TAKE","GO"]}
                        """ : "";
                    response = """
                        {"tick":3,"locator":{"id":"relay","position":{"x":1,"y":1}},
                         "units":[{"id":"remote","locator":true,"orders":["GO"]}%s],
                         "objects":[{"id":"pile:23","kind":"PILE","position":{"x":12,"y":5},"radiusMeters":2},
                                    {"id":"target:1","kind":"TARGET","position":{"x":14,"y":5}}],
                         "arena":{"units":[{"id":"blue-carrier","cargo":[],"position":{"x":4,"y":5}}],"piles":[]},
                         "telemetry":{"ground":{"carrier":{"position":{"x":1,"y":5}}},
                                      "nearbyPiles":[],"aircraft":{}}}
                        """.formatted(crew);
                }
                case "units/carrier/orders" -> {
                    order=json.readTree(exchange.getRequestBody());
                    if (throttleFirstOrder) {
                        throttleFirstOrder = false;
                        response="{\"error\":\"ORDER_RATE_LIMIT\",\"retryAfterMs\":1}"; status=429;
                    } else { response="{\"orderId\":77}"; status=202; }
                }
                case "orders/77" -> {
                    if (polls++==0) { response="{}"; status=404; }
                    else response="{\"orderId\":77,\"outcome\":\"ARRIVED\",\"tick\":12}";
                }
                case "campaign/advance" -> {
                    if (!"SUCCEEDED".equals(phase)) { status=409; response="{}"; }
                    else response="{\"completed\":true}";
                }
                default -> { response="{}"; status=404; }
            }
            byte[] data = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status,data.length);
            exchange.getResponseBody().write(data);
        }
    }

    @Test void readsEachRunningOrderAndTheLastConfirmedShot() throws Exception {
        var view = json.readValue("""
            {"arena":{"units":[{"id":"gun","activeOrderId":4,"activeOrderIds":[4,8],
            "headingRadians":0.2,"weaponHeadingRadians":-2.1,"weaponElevationRadians":0.3,"lastShotTick":108},
            {"id":"old","activeOrderId":2}]},"telemetry":{"orders":{"active":{"id":4,"type":"GO"},
            "running":[{"id":4,"type":"GO"},{"id":8,"type":"FIRE"}]}}}
            """, Observation.class);
        var gun = view.arena().units().getFirst();
        assertEquals(0.2, gun.headingRadians());
        assertEquals(-2.1, gun.weaponHeadingRadians());
        assertEquals(0.3, gun.weaponElevationRadians());
        assertEquals(108L, gun.lastShotTick());
        assertEquals(List.of(4L,8L), gun.activeOrderIds());
        assertEquals("FIRE", view.telemetry().orders().running().getLast().type());
        var old = view.arena().units().getLast();
        assertEquals(List.of(2L), old.activeOrderIds());
        assertNull(old.lastShotTick());
    }

    @Test void joinsWithExplicitRequestIdAndMovesByVisibleIds() throws Exception {
        var requestId = UUID.randomUUID();
        var room = client.connect(" example2 ",requestId);
        assertEquals(requestId.toString(),join.path("requestId").asText());
        assertEquals("EXAMPLE2",join.path("roomCode").asText());
        assertEquals(List.of("remote","carrier"),room.availableUnits().stream().map(u -> u.id()).toList());
        assertEquals(4,room.vehicle("blue-carrier").position().x());
        room.units().moveToPile("carrier",23);
        assertEquals("GO",order.path("type").asText());
        assertEquals(7.9,order.path("target").path("x").asDouble(),.001);
        assertFalse(order.path("target").has("z"));
        assertEquals(2,polls);
        assertThrows(IOException.class,() -> room.units().moveToPile("carrier",999));
        assertEquals(1,Collections.frequency(calls,"units/carrier/orders"));
    }
    @Test void resubmitsAnExplicitlyRateLimitedOrder() throws Exception {
        throttleFirstOrder = true;
        client.createCampaign().units().moveToPile("carrier",23);
        assertEquals(2, Collections.frequency(calls,"units/carrier/orders"));
        assertEquals(2,polls);
    }
    @Test void failureDoesNotAdvanceAndFinishedMissionIsNotReplayed() throws Exception {
        var room = client.createCampaign();
        assertEquals("recon",join.path("campaign").path("mission").asText());
        var player = new CampaignPlayer(Map.of("recon", r -> fail("Already finished")));
        phase = "FAILED";
        assertThrows(IOException.class, () -> player.play(room,msg -> {}));
        assertFalse(calls.contains("campaign/advance"));
        phase = "SUCCEEDED";
        assertEquals(List.of("recon"),player.play(room,msg -> {}));
        assertEquals(1,Collections.frequency(calls,"campaign/advance"));
    }
    @Test void peerReceivesSameMembershipAndPrivateAccessStaysOutOfNormalMessages() throws Exception {
        var room=client.createCampaign("recovery");
        var out=new ByteArrayOutputStream();
        room.writePlayerAccess(out,"recovery");
        var exported=json.readTree(out.toByteArray());
        assertEquals(ID.toString(),exported.path("gameId").asText());
        assertEquals("PLAYER",exported.path("role").asText());
        assertEquals("recovery",exported.path("mission").asText());
        assertEquals(room.id(),client.resume(new ByteArrayInputStream(out.toByteArray())).id());
        assertThrows(IOException.class,() -> new GameClient("https://example.test")
            .resume(new ByteArrayInputStream(out.toByteArray())));
        assertFalse(room.toString().contains("test-only"));
    }
    @Test void finalMissionIsHandledInTheSameRoom() throws Exception {
        mission = "recovery";
        var room = client.createCampaign(mission);
        var player = new CampaignPlayer(Map.of(mission, sameRoom -> {
            assertEquals(room.id(), sameRoom.id());
            assertFalse(calls.contains("campaign/advance"));
            phase = "SUCCEEDED";
        }));
        assertEquals(List.of(mission), player.play(room, msg -> {}));
        assertEquals(1, Collections.frequency(calls, "campaign/advance"));
    }
}

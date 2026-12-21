package dev.w22ndc.demo;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import dev.w22ndc.demo.actions.*;
import dev.w22ndc.demo.dto.*;
import dev.w22ndc.demo.dto.Observation.*;
import dev.w22ndc.demo.transport.WaveChannel;
import java.io.IOException;
import java.util.*;

/** A room-scoped view of the public network. Discovery always reads fresh locator samples. */
public final class GameRoom implements dev.w22ndc.demo.api.PlayerView {
    private static final ObjectMapper JSON = new ObjectMapper()
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private final W22ndcClient api;
    private final W22ndcClient.Room membership;
    private final Set<String> knownLocators = new LinkedHashSet<>();
    private final UnitActions actions;
    private final WorkshopActions workshop;

    GameRoom(W22ndcClient api, W22ndcClient.Room membership) {
        this.api = api;
        this.membership = membership;
        var orders = new dev.w22ndc.demo.transport.HttpOrders(api,membership);
        var receipts = new OrderTracker(orders);
        actions = new UnitActions(this,orders,receipts);
        workshop = new WorkshopActions(orders,receipts);
    }
    public String observationCode() { return membership.observationCode(); }
    public String controlCode() { return membership.controlCode(); }
    public String roomCode() { return membership.roomCode(); }
    public UUID id() { return membership.gameId(); }
    public String role() { return membership.role(); }
    public void ready(boolean value) throws IOException, InterruptedException { api.ready(membership,value); }
    public void position(int number) throws IOException, InterruptedException { api.position(membership,number); }
    public void rename(String name) throws IOException, InterruptedException { api.rename(membership,name); }
    public void startMatch() throws IOException, InterruptedException { api.startMatch(membership); }
    public UnitActions units() { return actions; }
    public WorkshopActions workshop() { return workshop; }
    public void leave() throws IOException, InterruptedException { api.leaveRoom(membership); }

    public record Commander(UUID id, String name, boolean self, boolean online, int reconnectSeconds, boolean agrees) {}
    public record Directive(long sequence, UUID commanderId, String name, String unitId, String action, Long orderId) {}
    public record Crew(List<Commander> commanders, List<Directive> orders, int votes, int required, int voteSeconds) {}
    public record Ballot(String surrender, int votes, int required, int voteSeconds) {}

    /** Only the caller's own side is included. Campaign rooms have no PvP crew. */
    public Optional<Crew> crew() throws IOException, InterruptedException {
        var value = slots().get("crew");
        return value == null || value.isNull() ? Optional.empty() : Optional.of(JSON.treeToValue(value, Crew.class));
    }

    public JsonNode slots() throws IOException, InterruptedException { return api.slots(membership); }

    public Ballot voteSurrender(boolean agree) throws IOException, InterruptedException {
        var value = api.voteSurrender(membership, agree);
        if (value.isEmpty()) return new Ballot(agree ? "APPROVED" : "WITHDRAWN", 0, 0, 0);
        return JSON.treeToValue(value, Ballot.class);
    }

    public interface Presence extends AutoCloseable {
        @Override void close();
    }

    /** Keeps one active PvP membership online between player actions. Closing stops
     * the signal, leaving the server's normal reconnection window open. */
    public Presence keepConnected() throws IOException, InterruptedException {
        if (crew().stream().flatMap(c -> c.commanders().stream()).noneMatch(Commander::self)) {
            throw new IllegalStateException("Only a PvP commander has a connection timeout");
        }
        var thread = Thread.ofVirtual().name("w22ndc-presence").start(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    Thread.sleep(3500);
                    var phase = session().phase();
                    if (!"WAITING".equals(phase) && !"RUNNING".equals(phase)) return;
                } catch (W22ndcClient.ApiError failure) {
                    if (Set.of(401, 403, 404, 410).contains(failure.status())) return;
                } catch (IOException transientFailure) {
                    // Reuse the same credential during the reconnect window.
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        });
        return thread::interrupt;
    }

    public Session session() throws IOException, InterruptedException {
        return JSON.treeToValue(api.session(membership), Session.class);
    }
    /** Returns true after the final mission. The membership and room codes survive the transition. */
    public boolean advance(String completedMission) throws IOException, InterruptedException {
        var reply = api.advanceCampaign(membership, completedMission);
        knownLocators.clear();
        return reply.path("completed").asBoolean();
    }
    public Observation observe(String locator) throws IOException, InterruptedException {
        return JSON.treeToValue(api.observe(membership, locator), Observation.class);
    }
    public List<Contact> report(String locator) throws IOException, InterruptedException {
        var objects = api.report(membership, locator).required("objects");
        return List.of(JSON.treeToValue(objects, Contact[].class));
    }
    /** Each group keeps its own optical view. In compact FFA frames only the first has systems and stock. */
    public record SensorGroup(String channel, Observation view, List<JsonNode> drones) {}

    public List<SensorGroup> sideObservations(boolean compact) throws IOException, InterruptedException {
        var snapshot = api.observations(membership, compact).required("observations");
        return List.copyOf(Arrays.asList(JSON.treeToValue(snapshot, SensorGroup[].class)));
    }

    public List<Observation> observations() throws IOException, InterruptedException {
        api.locators(membership).required("locators").forEach(id -> knownLocators.add(id.asText()));
        var pending = new ArrayDeque<>(knownLocators);
        var visited = new HashSet<String>();
        var views = new ArrayList<Observation>();
        while (!pending.isEmpty()) {
            String id = pending.remove();
            if (!visited.add(id)) continue;
            try {
                var view = observe(id);
                views.add(view);
                for (var unit : view.units()) if (unit.locator() && !visited.contains(unit.id())) {
                    knownLocators.add(unit.id());
                    pending.add(unit.id());
                }
            } catch (W22ndcClient.ApiError e) {
                if (e.status() != 404 && e.status() != 409) throw e;
            }
        }
        views.sort(Comparator.comparingLong(Observation::tick));
        return List.copyOf(views);
    }
    public List<Unit> availableUnits() throws IOException, InterruptedException {
        var units = new LinkedHashMap<String, Unit>();
        for (var view : observations()) for (var unit : view.units()) units.put(unit.id(), unit);
        return List.copyOf(units.values());
    }
    public List<Pile> visiblePiles() throws IOException, InterruptedException {
        var piles = new LinkedHashMap<Long, Pile>();
        for (var view : observations()) {
            for (var contact : view.objects()) if ("PILE".equals(contact.kind()) && contact.id().startsWith("pile:")) {
                long id = Long.parseLong(contact.id().substring(5));
                piles.putIfAbsent(id, new Pile(id, contact.position(), Objects.requireNonNullElse(contact.radiusMeters(), 0.0), false, false));
            }
            if (view.telemetry() != null && view.telemetry().nearbyPiles() != null)
                view.telemetry().nearbyPiles().forEach(p -> piles.put(p.id(), p));
            if (view.arena() != null && view.arena().piles() != null)
                view.arena().piles().forEach(p -> piles.put(p.id(), p));
        }
        return List.copyOf(piles.values());
    }
    public Vehicle vehicle(String unitId) throws IOException, InterruptedException {
        for (var view : observations().reversed()) {
            var t = view.telemetry();
            if (t != null) {
                if (t.ground() != null && t.ground().containsKey(unitId)) return t.ground().get(unitId).identified(unitId);
                if (t.aircraft() != null && t.aircraft().containsKey(unitId)) return t.aircraft().get(unitId).identified(unitId);
            }
            if (view.arena() != null) for (var unit : view.arena().units()) if (unitId.equals(unit.id())) return unit.vehicle();
        }
        throw new IOException("No current position for unit " + unitId);
    }
    public WaveChannel control(String unitId) throws IOException, InterruptedException {
        return WaveChannel.open(api.server(), membership, unitId);
    }
    /** Writes the existing JS client's private access-file format. The caller owns the stream. */
    public void writePlayerAccess(java.io.OutputStream target, String mission) throws IOException {
        if ("OBSERVER".equals(role())) throw new IOException("Expected player membership");
        var data = W22ndcClient.object().put("server",api.server().toString()).put("gameId",id().toString())
            .put("token",membership.token()).put("roomCode",roomCode()).put("observationCode",observationCode())
            .put("controlCode",controlCode()).put("role",role()).put("mission",mission);
        target.write(JSON.writeValueAsBytes(data));
    }
    public dev.w22ndc.demo.api.OrderGateway orders(){ return new dev.w22ndc.demo.transport.HttpOrders(api,membership); }
    public dev.w22ndc.demo.transport.WaveOrders waveOrders() throws IOException,InterruptedException {
        return dev.w22ndc.demo.transport.WaveOrders.open(api,membership);
    }
}

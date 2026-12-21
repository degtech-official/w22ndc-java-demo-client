package dev.w22ndc.demo;

import static org.junit.jupiter.api.Assertions.*;

import dev.w22ndc.demo.dto.Order;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Duration;
import java.util.List;

class FfaSessionTest {
    @Test
    @EnabledIfEnvironmentVariable(named = "W22_TEST_SERVER", matches = "http://127[.]0[.]0[.]1:[0-9]+")
    void twoCommandersOneSeatAndAViewer() throws Exception {
        var client = new GameClient(System.getenv("W22_TEST_SERVER"));
        var first = client.createMatch("ffa", false);
        var second = client.connect(first.controlCode(), java.util.UUID.randomUUID(), "Иван");
        var viewer = client.connect(first.observationCode());
        var enemy = client.connect(first.roomCode());
        try (var presence = first.keepConnected(); var ally = second.keepConnected()) {
            first.startMatch();
            var crew = second.crew().orElseThrow();
            assertEquals(2, crew.commanders().size());
            var author = crew.commanders().stream().filter(GameRoom.Commander::self).findFirst().orElseThrow();
            assertEquals("Иван", author.name());
            second.units().flare("blue-scout");
            assertEquals(author.id(), first.crew().orElseThrow().orders().getFirst().commanderId());
            assertTrue(enemy.crew().orElseThrow().orders().isEmpty());
            assertThrows(IllegalStateException.class, viewer::keepConnected);
            assertThrows(W22ndcClient.ApiError.class, () -> viewer.voteSurrender(true));
            assertEquals("PENDING", first.voteSurrender(true).surrender());
            assertEquals("WITHDRAWN", first.voteSurrender(false).surrender());
            second.leave();
            assertEquals("RUNNING", enemy.session().phase());
            assertEquals(1, first.crew().orElseThrow().required());
            first.leave();
            assertEquals("SUCCEEDED", enemy.session().phase());
            assertEquals("FAILED", viewer.session().phase());
        } finally {
            enemy.leave();
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(
            named = "W22_TEST_SERVER",
            matches = "http://127[.]0[.]0[.]1:[0-9]+")
    void controlsArePrivateAndBothTransportsReachTheSimulation() throws Exception {
        var client = new GameClient(System.getenv("W22_TEST_SERVER"));
        var host = client.createMatch("ffa", false);
        var other = client.connect(host.roomCode());
        try {
            host.startMatch();
            var view = host.observe("base").arena();
            assertEquals(1920, view.baseMaxHealth());
            assertEquals(42, client.economy().size());
            assertTrue(client.economy().get("regulator").unique());
            assertTrue(view.piles().stream().anyMatch(p -> p.count() > 0 && p.top() != null));
            var layout = view.workshop().layout();
            assertEquals(33.2, layout.reserved().widthMeters(), 1.e-6);
            assertEquals(16, layout.reserved().depthMeters(), 1.e-6);
            assertEquals(0, layout.facingX());
            assertEquals(0, layout.expansionY());
            assertEquals(1, Math.abs(layout.expansionX()));
            assertEquals(1, Math.abs(layout.facingY()));
            var bay = layout.bays().getFirst();
            assertEquals(bay.position().x(), bay.exit().x(), 1.e-6);
            assertEquals(bay.gate().y() + 2.5 * layout.facingY(), bay.exit().y(), 1.e-6);
            assertEquals(1, layout.bays().size());
            var first = view.systems().shop().lines().getFirst();
            assertEquals(layout.bays().getFirst().exit(), first.exit());
            assertEquals(view.workshop().exit(), first.exit());
            assertTrue(first.blocking().isEmpty());
            assertTrue(view.systems().units().get("blue-scout").flare());
            assertFalse(other.observe("base").arena().systems().units().containsKey("blue-scout"));
            var compact = host.sideObservations(true);
            assertTrue(compact.size() >= 2);
            assertEquals(
                    1, compact.stream().filter(g -> g.view().arena().systems() != null).count());
            assertEquals(
                    1, compact.stream().filter(g -> g.view().arena().workshop() != null).count());
            assertEquals(1, compact.stream().map(g -> g.view().tick()).distinct().count());
            var ids =
                    compact.stream()
                            .flatMap(g -> g.drones().stream())
                            .map(d -> d.required("unitId").asText())
                            .toList();
            assertTrue(ids.contains("blue-scout"));
            assertEquals(ids.size(), ids.stream().distinct().count());
            assertTrue(
                    host.sideObservations(false).stream()
                            .allMatch(g -> g.view().arena().systems() != null));
            assertEquals("FLARE_ACTIVE", host.units().flare("blue-scout").outcome());
            assertEquals("TARGET_LOST",
                    host.units().rearm("blue-collector","no-such-unit","mag").outcome());
            try (var wave = host.waveOrders()) {
                var receipts = new dev.w22ndc.demo.actions.OrderTracker(wave);
                long id = wave.send("blue-scout", new Order.Simple("FLARE"));
                assertEquals("NO_DECOY", receipts.await(id, Duration.ofSeconds(4)).outcome());
                long delivery = wave.send("blue-collector", new Order.RearmAlly("no-such-unit", List.of("mag")));
                assertEquals("TARGET_LOST", receipts.await(delivery, Duration.ofSeconds(4)).outcome());
                long job = wave.project(new Order.Project("FABRICATE", List.of("cpu")));
                assertEquals(
                        "UPGRADE_REQUIRED", receipts.await(job, Duration.ofSeconds(4)).outcome());
                assertThrows(java.io.IOException.class, () -> wave.cancelWorkshop(job));
            }
            var workshop = host.workshop();
            var id = workshop.recycle("unknown");
            assertEquals("UPGRADE_REQUIRED", workshop.await(id, Duration.ofSeconds(4)).outcome());
            assertThrows(W22ndcClient.ApiError.class, () -> workshop.cancel(id));
        } finally {
            try {
                other.leave();
            } finally {
                host.leave();
            }
        }
    }
}

package dev.w22ndc.demo.transport;

import static org.junit.jupiter.api.Assertions.*;

import dev.w22ndc.demo.dto.*;

import org.junit.jupiter.api.Test;

import java.util.List;

class WaveOrdersTest {
    @Test
    void partSerialCoordinatesAndQuantitiesSurviveEncoding() {
        assertEquals(
                List.of(32, 3L, "u", 8, List.of(11L, "cpu-1")),
                WaveOrders.frame(3, "u", new Order.Take(11, List.of("cpu-1"))));
        assertEquals(
                List.of(32, 4L, "u", 30, List.of(1408L, 7101L)),
                WaveOrders.frame(4, "u", new Order.Salvo(new Point(14.08, 71.01))));
        assertEquals(
                List.of(32, 5L, "u", 23, List.of("v", 0, 21)),
                WaveOrders.frame(5, "u", new Order.Materials("v", 0, 21)));
        assertEquals(
                List.of(32, 6L, "u", 24, List.of("v", 1)),
                WaveOrders.frame(6, "u", new Order.Patch("v", 1)));
        assertEquals(
                List.of(32, 7L, "workshop", 36, List.of("cpu")),
                WaveOrders.frame(7, "workshop", new Order.Project("FABRICATE", List.of("cpu"))));
        assertEquals(List.of(32, 8L, "u", 24, java.util.Arrays.asList("v", null, "cell-x")),
                WaveOrders.frame(8, "u", new Order.Patch("v", null, List.of("cell-x"))));
        assertEquals(List.of(32, 11L, "u", 24, java.util.Arrays.asList("v", null, null, "cpu-a")),
                WaveOrders.frame(11, "u", new Order.Patch("v", null, null, "cpu-a")));
        assertEquals(List.of(32, 12L, "u", 24, List.of("v", 8, "donor", "motor-a")),
                WaveOrders.frame(12, "u", new Order.Patch("v", 8, List.of("donor"), "motor-a")));
        assertEquals(List.of(32, 9L, "u", 15, List.of("v","arm-x")),
                WaveOrders.frame(9, "u", new Order.Focus("v", List.of("arm-x"))));
        assertEquals(List.of(32, 10L, "u", 17, List.of("ammo-ap-1")),
                WaveOrders.frame(10, "u", new Order.PartAction("REARM", List.of("ammo-ap-1"))));
        assertThrows(IllegalArgumentException.class, () -> new Order.Materials(null, -1, 50));
        assertThrows(
                IllegalArgumentException.class, () -> new Order.Project("EXTEND", List.of("id")));
    }
}

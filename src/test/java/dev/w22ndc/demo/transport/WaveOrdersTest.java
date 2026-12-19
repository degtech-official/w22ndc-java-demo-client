package dev.w22ndc.demo.transport;

import static org.junit.jupiter.api.Assertions.*;

import dev.w22ndc.demo.dto.*;

import org.junit.jupiter.api.Test;

import java.util.List;

class WaveOrdersTest {
    @Test
    void boardingIsAnExplicitChoice() {
        assertEquals(List.of(32, 4L, "u", 25, List.of("v")),
                WaveOrders.frame(4, "u", new Order.OnUnit("SWAP_CPU","v")));
        assertEquals(List.of(32, 5L, "u", 40, List.of("v")),
                WaveOrders.frame(5, "u", new Order.OnUnit("BOARD_SWAP","v")));
    }

    @Test
    void refitKeepsNullPositionsAndBothSerials() {
        assertEquals(List.of(32, 4L, "u", 39, List.of("v","old","new")),
                WaveOrders.frame(4, "u", new Order.Refit("v","old",List.of("new"))));
        assertEquals(List.of(32, 5L, "u", 39, java.util.Arrays.asList("v","old",null)),
                WaveOrders.frame(5, "u", new Order.Refit("v","old",null)));
        assertEquals(List.of(32, 6L, "u", 39, java.util.Arrays.asList("v",null,"new")),
                WaveOrders.frame(6, "u", new Order.Refit("v",null,List.of("new"))));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> new Order.Refit("v",null,null));
    }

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
        assertEquals(List.of(32, 13L, "carrier", 17, List.of("ally", "ammo-2")),
                WaveOrders.frame(13, "carrier", new Order.RearmAlly("ally", List.of("ammo-2"))));
        assertThrows(IllegalArgumentException.class, () -> new Order.RearmAlly(" ", List.of("ammo-2")));
        assertThrows(IllegalArgumentException.class, () -> new Order.RearmAlly("v", List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Order.Materials(null, -1, 50));
        assertThrows(
                IllegalArgumentException.class, () -> new Order.Project("EXTEND", List.of("id")));
    }
}

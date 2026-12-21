package dev.w22ndc.demo.campaign;

import dev.w22ndc.demo.GameRoom;
import java.time.Duration;
import dev.w22ndc.demo.actions.ScoutActions;
import dev.w22ndc.demo.dto.*;
import dev.w22ndc.demo.dto.Observation.*;
import java.io.IOException;
import java.util.*;

/** One logistics strategy, driven by the current recipe, cargo, observed pile contents and quality threshold. */
public final class AssemblyStrategy implements MissionStrategy {
    private final int pileCount;
    public AssemblyStrategy(int pileCount) { this.pileCount = pileCount; }

    public void play(GameRoom room) throws IOException, InterruptedException {
        String scout = ReconStrategy.locator(room);
        var first = room.observe(scout).telemetry();
        if (first.aircraft().values().stream().anyMatch(v -> v.weapon()!=null)) return;
        String collector = room.availableUnits().stream().filter(u -> u.supports("TAKE")).findFirst()
            .orElseThrow(() -> new IOException("No collector in contact")).id();
        var existing = room.vehicle(collector).cargo();
        if (!existing.parts().isEmpty() || !existing.wagons().isEmpty()) {
            deliver(room,scout,collector,first.workshop());
            first = room.observe(scout).telemetry();
        }
        var search = new ScoutActions(room,scout);
        var sources = toCollect(first.workshop(),null).isEmpty() ? List.<Contact>of() :
            search.discover(c -> "PILE".equals(c.kind()),pileCount);
        if (!sources.isEmpty()) room.report(scout);
        for (var contact : sources) {
            var current = room.observe(scout).telemetry();
            if (toCollect(current.workshop(),null).isEmpty()) break;
            long pile = Long.parseLong(contact.id().substring("pile:".length()));
            // The scout can remember a pile after it has left the current field of view.
            if (room.visiblePiles().stream().noneMatch(p -> p.id()==pile))
                room.units().move(scout,contact.position(),null).require("ARRIVED");
            room.units().moveToPile(collector,pile);
            collect(room,scout,collector,pile,contact.position());
            var cargo = room.vehicle(collector).cargo();
            if (!cargo.parts().isEmpty() || !cargo.wagons().isEmpty()) {
                deliver(room,scout,collector,current.workshop());
            }
        }
        var shop = awaitDeliveries(room, scout, collector);
        var chosen = new ArrayList<String>();
        for (var type : shop.recipe()) {
            var part = shop.stock().stream().filter(p -> fits(p,type,shop.requiredPartCondition()) && !chosen.contains(p.id()))
                .min(Comparator.comparingDouble(Part::massKg)).orElseThrow(() -> new IOException("Missing usable " + type));
            chosen.add(part.id());
        }
        var result = room.workshop().assemble(chosen);
        if ("PAD_BLOCKED".equals(result.outcome())) {
            var exit = shop.exit();
            if (exit == null) throw new IOException("Missing workshop exit in telemetry");
            if (room.vehicle(collector).position().distance(exit) < 3)
                room.units().navigate(collector, new Point(exit.x()+5, exit.y()+5));
            if (room.vehicle(scout).position().distance(exit) < 3)
                room.units().move(scout, new Point(exit.x()+6,exit.y()), null).require("ARRIVED");
            result = room.workshop().assemble(chosen);
        }
        result.require("ASSEMBLED");
    }
    private static void deliver(GameRoom room, String scout, String collector, Workshop shop) throws IOException, InterruptedException {
        // Align the trailer outside the gate. The offset keeps the exit clear
        // while the chassis remains inside the workshop's service radius.
        if (shop.exit() == null || shop.position() == null) throw new IOException("Missing workshop geometry");
        var gate = shop.exit();
        var direction = shop.position().bearingTo(gate);
        var lane = gate.offset(direction + Math.PI/2, 4);
        room.units().navigate(collector, lane.offset(direction, 8));
        // A heavy trailer may settle short of a precise waypoint. The server
        // exposes the actual service area. Stop only our own approach order.
        var target = lane.offset(direction, .85);
        var orders = room.orders();
        long receipt = orders.send(collector,new Order.Move(new Order.Target(target.x(),target.y(),null)));
        long start = System.nanoTime();
        while (true) {
            var result = orders.result(receipt);
            if (result.isPresent()) {
                result.get().require("ARRIVED");
                break;
            }
            var view = room.observe(scout).telemetry().workshop();
            if (view.docked()!=null && view.docked().contains(collector)) {
                if (orders.remove(collector,receipt)) break;
                // The move may have completed while we were reading telemetry.
                continue;
            }
            if (System.nanoTime()-start>Duration.ofSeconds(30).toNanos()) {
                orders.remove(collector,receipt);
                throw new IOException("Unable to reach the workshop service area");
            }
            Thread.sleep(150);
        }
        room.units().unload(collector).require("DONE");
    }
    // The tractor can work immediately after DONE. Only the final assembly
    // depends on the arrival of the last required serial number.
    private static Workshop awaitDeliveries(GameRoom room, String scout, String collector)
            throws IOException, InterruptedException {
        var deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
        while (true) {
            var shop = room.observe(scout).telemetry().workshop();
            var yard = shop.reception();
            if (missing(shop, null, false).isEmpty() || yard == null
                    || yard.flights().stream().noneMatch(f -> collector.equals(f.owner().source()))
                    && yard.parked().stream().noneMatch(c -> collector.equals(c.owner().source()))) return shop;
            if (System.nanoTime() >= deadline) throw new IOException("Workshop delivery did not finish");
            Thread.sleep(150);
        }
    }

    private static boolean fits(Part part,String type,int threshold) {
        // A flight recipe needs a hull the collected flight engine can lift.
        return type.equals(part.type()) && part.condition() >= threshold && (!"HULL".equals(type) ||
            "XS".equals(part.hullClass()) || "S".equals(part.hullClass()) || part.hullClass()==null && part.massKg()<=30);
    }
    private static List<String> toCollect(Workshop shop, Cargo cargo) {
        return missing(shop, cargo, true);
    }

    private static List<String> missing(Workshop shop, Cargo cargo, boolean includeInbound) {
        var parts = new ArrayList<>(shop.stock());
        if (includeInbound && shop.reception() != null) {
            shop.reception().parked().forEach(c -> parts.add(c.part()));
            shop.reception().flights().forEach(f -> parts.addAll(f.items()));
        }
        if (cargo != null) {
            parts.addAll(cargo.parts());
            cargo.wagons().forEach(w -> parts.add(w.part()));
        }
        var result = new ArrayList<String>();
        for (var type : shop.recipe()) {
            var fit = parts.stream().filter(p -> fits(p,type,shop.requiredPartCondition())).findFirst();
            if (fit.isEmpty()) result.add(type);
            else parts.remove(fit.get());
        }
        return result;
    }
    private void collect(GameRoom room,String scout,String unit,long pile,Point source) throws IOException, InterruptedException {
        var actions = room.units();
        for (int i=0; i<100; i++) {
            var view = room.observe(scout).telemetry();
            var cargo = room.vehicle(unit).cargo();
            var needed = toCollect(view.workshop(),cargo);
            if (needed.isEmpty()) return;
            if (room.visiblePiles().stream().noneMatch(p -> p.id()==pile)) return;
            var part = cargo.heldPart();
            if (part == null) {
                actions.facePile(unit,pile).require("DONE");
                var receipt = actions.take(unit,pile);
                if ("PILE_EMPTY".equals(receipt.outcome())) return;
                receipt.require("DONE");
                part = room.vehicle(unit).cargo().heldPart();
                if (part == null) throw new IOException("TAKE completed without cargo telemetry");
            }
            if (needed.contains(part.type()) && fits(part,part.type(),view.workshop().requiredPartCondition())) {
                if (part.towOnly() || cargo.areaM2()+part.areaM2()>cargo.capacityM2()) {
                    var attached = actions.hitch(unit);
                    // The preceding pile or discarded parts can occupy the space behind us.
                    // A first trailer follows the chassis, later ones follow the last wagon.
                    if ("HITCH_BLOCKED".equals(attached.outcome()) && cargo.wagons().isEmpty()) {
                        double towards = room.vehicle(unit).position().bearingTo(source);
                        for (double offset : new double[]{-.55,.55,-1.1,1.1,-1.75,1.75,-2.35,2.35}) {
                            actions.turn(unit,towards+offset).require("DONE");
                            attached = actions.hitch(unit);
                            if (!"HITCH_BLOCKED".equals(attached.outcome())) break;
                        }
                    }
                    attached.require("DONE");
                }
                else actions.load(unit).require("DONE");
            } else {
                double towards = room.vehicle(unit).position().bearingTo(source);
                boolean placed = false;
                for (double offset : new double[]{-Math.PI/2, Math.PI/2, Math.PI}) {
                    actions.turn(unit,towards+offset).require("DONE");
                    var result = actions.putOnGround(unit);
                    if ("PLACEMENT_BLOCKED".equals(result.outcome())) continue;
                    result.require("DONE");
                    if (Objects.equals(result.pileId(),pile)) continue;
                    placed = true;
                    break;
                }
                if (!placed) throw new IOException("No free ground beside pile " + pile);
            }
        }
        throw new IOException("No progress sorting pile " + pile);
    }
}

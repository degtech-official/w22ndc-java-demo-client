package dev.w22ndc.demo.actions;

import dev.w22ndc.demo.api.*;
import dev.w22ndc.demo.dto.*;
import dev.w22ndc.demo.dto.Observation.Pile;
import java.io.IOException;
import java.time.Duration;
import java.util.List;

/** Synchronous actions return the server's final receipt, including rejected gameplay outcomes. */
public final class UnitActions {
    private final PlayerView room;
    private final OrderGateway orders;
    private final OrderTracker receipts;
    private final Navigation navigation;
    public UnitActions(PlayerView room, OrderGateway orders, OrderTracker receipts) {
        this.room = room;
        this.orders = orders;
        this.receipts = receipts;
        navigation = new Navigation(room, this);
    }
    private OrderResult execute(String id, Order action) throws IOException, InterruptedException {
        return receipts.await(orders.send(id,action), Duration.ofSeconds(90));
    }
    public OrderResult move(String id, Point target, Double altitude) throws IOException, InterruptedException {
        return receipts.await(orders.send(id,new Order.Move(new Order.Target(target.x(),target.y(),altitude))),Duration.ofSeconds(120));
    }
    /**
     * Navigation may abandon one stalled ground waypoint. A raw move() still
     * returns only the real server receipt and never reports a synthetic arrival.
     */
    boolean leg(String id, Point waypoint) throws IOException,InterruptedException {
        long receipt=orders.send(id,new Order.Move(new Order.Target(waypoint.x(),waypoint.y(),null)));
        long start=System.nanoTime(), progress=start, sample=start+Duration.ofSeconds(1).toNanos();
        double remaining=Double.POSITIVE_INFINITY;
        while (true) {
            var result=orders.result(receipt);
            if (result.isPresent()) {
                var done=result.get();
                if ("COLLISION".equals(done.outcome()) || "TRAILER_COLLISION".equals(done.outcome())) return false;
                done.require("ARRIVED");
                return true;
            }
            long now=System.nanoTime();
            if (now>=sample) {
                var unit=room.vehicle(id);
                double distance=unit.position().distance(waypoint);
                if (distance<remaining-.04) { remaining=distance; progress=now; }
                if (unit.cargo()!=null && now-progress>Duration.ofSeconds(4).toNanos() && orders.remove(id,receipt)) {
                    // When the trailer is resting near a bend, continue from
                    // the measured pose. A distant obstacle needs a detour.
                    return distance<=.56;
                }
                sample=now+Duration.ofMillis(380).toNanos();
            }
            if (now-start>Duration.ofSeconds(120).toNanos()) {
                orders.remove(id,receipt);
                throw new IOException("Timed out navigating to "+waypoint);
            }
            Thread.sleep(100);
        }
    }
    public void navigate(String id, Point target) throws IOException, InterruptedException { navigation.go(id, target); }

    /** Stops at the near edge of a visible pile, leaving clearance for its physical body. */
    public void moveToPile(String unitId, long pileId) throws IOException, InterruptedException {
        Pile pile = room.visiblePiles().stream().filter(p -> p.id() == pileId).findFirst()
            .orElseThrow(() -> new IOException("Pile outside current telemetry: " + pileId));
        Point from = room.vehicle(unitId).position();
        double bearing = pile.position().bearingTo(from);
        double standOff = pile.radiusMeters() + 2.1;
        if (from.distance(pile.position()) <= standOff + 0.1) return;
        navigate(unitId, pile.position().offset(bearing, standOff));
    }
    public OrderResult facePile(String id, long pile) throws IOException, InterruptedException { return onPile(id, "FACE_PILE", pile); }
    public OrderResult take(String id, long pile) throws IOException, InterruptedException { return onPile(id, "TAKE", pile); }
    public OrderResult inspect(String id, long pile) throws IOException, InterruptedException { return onPile(id, "INSPECT", pile); }
    private OrderResult onPile(String id, String type, long pile) throws IOException, InterruptedException {
        return execute(id, new Order.PileAction(type,pile));
    }
    public OrderResult turn(String id, double angle) throws IOException, InterruptedException {
        return execute(id, new Order.Turn(angle));
    }
    public OrderResult fire(String id) throws IOException, InterruptedException { return simple(id, "FIRE"); }
    public OrderResult putOnGround(String id) throws IOException, InterruptedException { return simple(id, "PUT_GROUND"); }
    public OrderResult load(String id) throws IOException, InterruptedException { return simple(id, "PUT_CARGO"); }
    public OrderResult hitch(String id) throws IOException, InterruptedException { return simple(id, "HITCH"); }
    public OrderResult unload(String id) throws IOException, InterruptedException { return simple(id, "UNLOAD"); }
    private OrderResult simple(String id, String type) throws IOException, InterruptedException {
        return execute(id, new Order.Simple(type));
    }
    public OrderResult repair(String id, String otherId, List<String> spares) throws IOException, InterruptedException {
        return execute(id, new Order.Repair(otherId,spares));
    }
    public long submit(String id,Order intent) throws IOException,InterruptedException {return orders.send(id,intent);}
    public OrderResult take(String id,long pile,String item) throws IOException,InterruptedException {
        return execute(id,new Order.Take(pile,List.of(item)));
    }
    public OrderResult fire(String id,String target) throws IOException,InterruptedException {
        return execute(id,new Order.OnUnit("FIRE",target));
    }
    public OrderResult dropCargo(String id,String partId) throws IOException,InterruptedException {
        return execute(id,new Order.PartAction("DROP_CARGO",List.of(partId)));
    }
    public OrderResult detach(String id) throws IOException,InterruptedException {return simple(id,"DETACH");}
    public OrderResult detachTrain(String id) throws IOException,InterruptedException {return simple(id,"DETACH_TRAIN");}
    public OrderResult disassemble(String id) throws IOException,InterruptedException {return simple(id,"DISASSEMBLE");}
    public OrderResult rearm(String id) throws IOException,InterruptedException {return simple(id,"REARM");}
    public OrderResult loadPart(String id,String item) throws IOException,InterruptedException {
        return execute(id,new Order.PartAction("LOAD_ID",List.of(item)));
    }
    public OrderResult loadRaw(String id,int metal,int electronics) throws IOException,InterruptedException {
        return execute(id,new Order.Materials(null,metal,electronics));
    }
    public OrderResult unloadRaw(String id) throws IOException,InterruptedException {return simple(id,"UNLOAD_RAW");}
    public OrderResult passRaw(String id,String other,int metal,int electronics) throws IOException,InterruptedException {
        return execute(id,new Order.Materials(java.util.Objects.requireNonNull(other),metal,electronics));
    }
    public OrderResult handoff(String id,String other,String item) throws IOException,InterruptedException {
        return execute(id,new Order.Handoff(other,List.of(item)));
    }
    public OrderResult patch(String id,String other,Integer points) throws IOException,InterruptedException {
        return execute(id,new Order.Patch(other,points));
    }
    public OrderResult patchComponent(String id,String other,String mount,Integer points,String donor) throws IOException,InterruptedException {
        return execute(id,new Order.Patch(other,points,donor == null ? null : List.of(donor),java.util.Objects.requireNonNull(mount)));
    }
    public OrderResult patch(String id,String other,Integer points,String donor) throws IOException,InterruptedException {
        return execute(id,new Order.Patch(other,points,List.of(donor)));
    }
    public OrderResult refit(String id,String other,String mount,String spare) throws IOException,InterruptedException {
        return execute(id,new Order.Refit(other,mount,spare == null ? null : List.of(spare)));
    }
    public OrderResult focus(String id,String other,String component) throws IOException,InterruptedException {
        return execute(id,new Order.Focus(other,List.of(component)));
    }
    public OrderResult rearm(String id,String magazine) throws IOException,InterruptedException {
        return execute(id,new Order.PartAction("REARM",List.of(magazine)));
    }
    /** The supplier uses its manipulator to install one carried magazine on a stopped ally. */
    public OrderResult rearm(String supplier,String ally,String magazine) throws IOException,InterruptedException {
        return execute(supplier,new Order.RearmAlly(ally,List.of(magazine)));
    }
    /** Jump from contact onto an enemy ground chassis and replace its processor. */
    public OrderResult boardSwap(String id,String target) throws IOException,InterruptedException {
        return execute(id,new Order.OnUnit("BOARD_SWAP",target));
    }
    public OrderResult swapCpu(String id,String target) throws IOException,InterruptedException {
        return execute(id,new Order.OnUnit("SWAP_CPU",target));
    }
    public OrderResult flare(String id) throws IOException,InterruptedException {return simple(id,"FLARE");}
    public OrderResult service(String id) throws IOException,InterruptedException {return simple(id,"SERVICE");}
    public OrderResult service(String id,String item) throws IOException,InterruptedException {
        return execute(id,new Order.PartAction("SERVICE",List.of(item)));
    }
    public OrderResult touch(String id,String target) throws IOException,InterruptedException {
        return execute(id,new Order.OnUnit("TOUCH",target));
    }
    public OrderResult release(String id) throws IOException,InterruptedException {return simple(id,"RELEASE");}
    public OrderResult salvo(String id,Point target) throws IOException,InterruptedException {
        return execute(id,new Order.Salvo(target));
    }
    public OrderResult pulse(String id) throws IOException,InterruptedException {return simple(id,"PULSE");}
}

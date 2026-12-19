package dev.w22ndc.demo.actions;

import dev.w22ndc.demo.api.PlayerView;
import dev.w22ndc.demo.dto.Point;
import java.io.IOException;
import java.util.*;

/** Routes GO around the rectangular footprints visible to the player's locators. */
final class Navigation {
    private final PlayerView room;
    private final UnitActions units;
    Navigation(PlayerView room, UnitActions units) { this.room = room; this.units = units; }

    record Box(double left, double right, double bottom, double top) {
        boolean crosses(Point a, Point b) {
            if (a.x()>left && a.x()<right && a.y()>bottom && a.y()<top) {
                // A fresh pile may expand its clearance around the parked collector. Permit an outward departure.
                double cx = (left+right)/2, cy = (bottom+top)/2;
                if ((a.x()-cx)*(b.x()-a.x()) + (a.y()-cy)*(b.y()-a.y()) >= 0) return false;
            }
            double[] span = {0, 1};
            return clips(a.x(), b.x() - a.x(), left, right, span) && clips(a.y(), b.y() - a.y(), bottom, top, span);
        }
        private boolean clips(double origin, double delta, double lo, double hi, double[] span) {
            if (Math.abs(delta) < 1e-8) return origin > lo && origin < hi;
            double near = (lo-origin)/delta, far = (hi-origin)/delta;
            span[0] = Math.max(span[0], Math.min(near, far));
            span[1] = Math.min(span[1], Math.max(near, far));
            return span[0] < span[1];
        }
    }
    static List<Point> route(Point start, Point end, List<Box> walls) throws IOException {
        var nodes = new ArrayList<Point>(List.of(start, end));
        for (var b : walls) for (double x : new double[]{b.left-.25, b.right+.25})
            for (double y : new double[]{b.bottom-.25, b.top+.25}) if (x > 0 && y > 0) nodes.add(new Point(x,y));
        int size = nodes.size();
        var cost = new double[size];
        var previous = new int[size];
        var done = new boolean[size];
        Arrays.fill(cost, Double.POSITIVE_INFINITY);
        cost[0] = 0;
        while (true) {
            int best = -1;
            for (int i=0; i<size; i++) if (!done[i] && Double.isFinite(cost[i]) && (best < 0 || cost[i] < cost[best])) best=i;
            if (best < 0) throw new IOException("No observed route to " + end);
            if (best == 1) break;
            done[best] = true;
            var from = nodes.get(best);
            for (int i=0; i<size; i++) {
                var to = nodes.get(i);
                double next = cost[best] + from.distance(to);
                if (next < cost[i] && walls.stream().noneMatch(w -> w.crosses(from,to))) {
                    cost[i] = next;
                    previous[i] = best;
                }
            }
        }
        var result = new LinkedList<Point>();
        for (int i=1; i!=0; i=previous[i]) result.addFirst(nodes.get(i));
        return result;
    }
    void go(String id, Point target) throws IOException, InterruptedException {
        var vehicle = room.vehicle(id);
        var walls = new ArrayList<Box>();
        var observations = room.observations();
        for (var view : observations) for (var contact : view.objects()) {
            if (!"WALL".equals(contact.kind()) || vehicle.altitudeMeters() > contact.heightMeters()+1) continue;
            var p = contact.position();
            double w = contact.widthMeters()/2 + 1.8, h = contact.depthMeters()/2 + 1.8;
            var box = new Box(p.x()-w,p.x()+w,p.y()-h,p.y()+h);
            if (!walls.contains(box)) walls.add(box);
        }
        boolean arenaGroundUnit = vehicle.altitudeMeters()<.5 && observations.stream().anyMatch(v -> v.arena()!=null);
        if (vehicle.cargo()!=null || arenaGroundUnit) for (var pile : room.visiblePiles()) {
            var p = pile.position();
            double r = pile.radiusMeters()+1.3;
            if (Math.abs(target.x()-p.x()) < r && Math.abs(target.y()-p.y()) < r) continue;
            walls.add(new Box(p.x()-r,p.x()+r,p.y()-r,p.y()+r));
        }
        var start = vehicle.position();
        for (int attempt=0; attempt<4; attempt++) {
            boolean blocked = false;
            for (var stop : route(start,target,walls)) {
                if (units.leg(id,stop)) continue;
                var hit = room.vehicle(id).position();
                double heading = hit.bearingTo(stop);
                boolean escaped = false;
                for (double offset : new double[]{Math.PI/2,-Math.PI/2,Math.PI}) {
                    var side = hit.offset(heading+offset,4+attempt*2);
                    if (side.x()<=0 || side.y()<=0) continue;
                    if (units.leg(id,side)) { start=room.vehicle(id).position(); escaped=true; break; }
                }
                if (!escaped) throw new IOException("Unit " + id + " blocked at " + hit);
                blocked=true;
                break;
            }
            if (!blocked) return;
        }
        throw new IOException("Unit " + id + " cannot reach " + target);
    }
}

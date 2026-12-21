package dev.w22ndc.demo.dto;

import java.util.List;
import java.util.Map;

/**
 * One locator sample. Optional equipment and telemetry depend on radio contact and capabilities.
 */
public record Observation(
        long tick,
        Locator locator,
        List<Unit> units,
        List<Contact> objects,
        Telemetry telemetry,
        Arena arena) {
    public record Unit(String id, boolean locator, List<String> orders) {
        public boolean supports(String action) {
            return orders != null && orders.contains(action);
        }
    }

    public record Locator(String id, Point position, double altitudeMeters) {}

    public record Contact(
            String id,
            String kind,
            Point position,
            double altitudeMeters,
            double widthMeters,
            double depthMeters,
            double heightMeters,
            Double radiusMeters) {}

    public record Pile(
            long id,
            Point position,
            double radiusMeters,
            boolean canReach,
            boolean canInteract,
            int count,
            Part top,
            List<Part> contents,
            Part inspectedTop,
            String inspectedKind, Double frontRadians, String zone, Double groundMeters, Double cartHeadingRadians) {
        public Pile(long id, Point position, double radiusMeters, boolean canReach, boolean canInteract,
                int count, Part top, List<Part> contents, Part inspectedTop, String inspectedKind, Double frontRadians) {
            this(id,position,radiusMeters,canReach,canInteract,count,top,contents,inspectedTop,
                    inspectedKind,frontRadians,null,null,null);
        }
        public Pile(
                long id,
                Point position,
                double radiusMeters,
                boolean canReach,
                boolean canInteract) {
            this(id, position, radiusMeters, canReach, canInteract, 0, null, null, null, null, null);
        }
    }

    public record Center(Point position, double radioRadius) {}

    public record Part(
            String id,
            String type,
            int condition,
            double areaM2,
            boolean towOnly,
            String hullClass,
            double massKg) {}

    public record Wagon(Part part, Point position, Double radiusMeters) {
        public Wagon(Part part) { this(part, null, null); }
    }

    public record Cargo(
            Part heldPart,
            double capacityM2,
            double areaM2,
            List<Part> parts,
            List<Wagon> wagons) {}

    public record Weapon(double rangeMeters, int rounds, Double weaponHeadingRadians,
                         Double weaponElevationRadians, Long lastShotTick) {
        public Weapon(double rangeMeters, int rounds) {
            this(rangeMeters, rounds, null, null, null);
        }
    }

    public record Active(long id, String type) {}

    public record OrderView(Active active, int pending, List<Active> running) {
        public OrderView {
            if (running == null) running = active == null ? List.of() : List.of(active);
        }
    }

    public record Vehicle(
            String id, Point position, double altitudeMeters, Cargo cargo, Weapon weapon) {
        public Vehicle identified(String unitId) {
            return new Vehicle(unitId, position, altitudeMeters, cargo, weapon);
        }
    }

    public record Footprint(Point center, double widthMeters, double depthMeters, double heightMeters) {}

    public record Bay(int line, Point position, Point gate, Point exit) {}

    public record WorkshopLayout(Footprint building, Footprint reserved, Footprint storage,
            int facingX, int facingY, int expansionX, int expansionY, double laneSpacingMeters, List<Bay> bays) {}

    public record Visit(int berth, String source, long ticket) {}

    public record Cart(Visit owner, Point position, double headingRadians, Part part, long sinceTick) {}

    public record Flight(int carrier, Visit owner, String kind, String cartId, Point pad, Point position,
                         double headingRadians, long startedTick, long pickupTick, long arrivalTick,
                         List<Part> items, Raw raw) {}

    public record Reception(int carriers, int freeBerths, double receivingRadiusMeters, double carrierRadiusMeters,
                            List<Visit> visitors, List<Cart> parked, List<Flight> flights) {}

    public record Workshop(
            List<Part> stock,
            List<String> recipe,
            List<String> missing,
            int requiredPartCondition,
            Point position,
            Point exit,
            List<String> docked, WorkshopLayout layout, Reception reception) {
        public Workshop(List<Part> stock, List<String> recipe, List<String> missing, int requiredPartCondition,
                Point position, Point exit, List<String> docked) {
            this(stock, recipe, missing, requiredPartCondition, position, exit, docked, null, null);
        }
        public Workshop(List<Part> stock, List<String> recipe, List<String> missing, int requiredPartCondition) {
            this(stock, recipe, missing, requiredPartCondition, null, null, List.of());
        }
    }

    public record Recovery(Point pad, double rangeMeters, boolean canRepair, List<Part> spares) {}

    public record Telemetry(
            Center center,
            double maxAltitudeMeters,
            String stage,
            Map<String, Vehicle> aircraft,
            Map<String, Vehicle> ground,
            List<Pile> nearbyPiles,
            Workshop workshop,
            Recovery recovery,
            OrderView orders) {}

    /** PvP transmits cargo as a list and advertises orders on each arena unit. */
    public record Model(boolean xsHull, boolean battery, List<String> parts) {}

    public record ArenaUnit(
            String id,
            Point position,
            double altitudeMeters,
            List<Part> cargo,
            List<String> orders,
            Part heldPart,
            List<Part> tow,
            int health,
            int maxHealth,
            Integer rounds,
            Model model,
            Long activeOrderId,
            double massKg,
            List<Long> activeOrderIds,
            Double headingRadians,
            Double weaponHeadingRadians,
            Double weaponElevationRadians,
            Long lastShotTick, List<Point> towPositions) {
        public ArenaUnit {
            towPositions = towPositions == null ? List.of() : List.copyOf(towPositions);
            if (activeOrderIds == null) {
                activeOrderIds = activeOrderId == null ? List.of() : List.of(activeOrderId);
            }
        }

        public ArenaUnit(
                String id,
                Point position,
                double altitudeMeters,
                List<Part> cargo,
                List<String> orders) {
            this(
                    id,
                    position,
                    altitudeMeters,
                    cargo,
                    orders,
                    null,
                    List.of(),
                    0,
                    0,
                    null,
                    null,
                    null,
                    0,
                    List.of(),
                    null,
                    null,
                    null,
                    null,
                    List.of());
        }

        public Vehicle vehicle() {
            return new Vehicle(id, position, altitudeMeters, null, null);
        }
    }

    public record Raw(int m, int e) {}

    public record Price(
            String key, double kg, Raw price, int cut, int make, int tier, boolean unique) {}

    public record Stock(Part part, String kind, int rounds, Raw recovery) {}

    public record ArenaWorkshop(
            List<Stock> stock,
            String tier,
            int requiredPartCondition,
            Point position,
            Point exit,
            List<String> docked,
            List<String> blocking,
            WorkshopLayout layout, Reception reception) {
        public ArenaWorkshop(List<Stock> stock, String tier, int requiredPartCondition, Point position, Point exit,
                List<String> docked, List<String> blocking) {
            this(stock, tier, requiredPartCondition, position, exit, docked, blocking, null, null);
        }
    }

    public record AssemblyLine(int line, Long receipt, String job, Long ready, boolean blocked,
            Point exit, List<String> blocking) {
        public AssemblyLine(int line, Long receipt, String job, Long ready, boolean blocked) {
            this(line, receipt, job, ready, blocked, null, List.of());
        }
    }

    public record Factory(
            List<AssemblyLine> lines,
            int waiting,
            boolean recycler,
            Raw raw,
            List<String> unique,
            String working,
            String type,
            Long conversion,
            Long ready,
            boolean press,
            int held,
            int blocked) {}

    public record Equipment(
            String paint,
            int armor,
            int maxArmor,
            boolean flare,
            long flareUntil,
            int uses,
            long ready,
            String socket,
            Integer condition,
            Raw raw,
            String task,
            String target,
            Long began,
            Long due,
            boolean spentDrop,
            boolean armed,
            String relay,
            Double linkFloor,
            Hit lastHit) {}

    public record Hit(long tick, int hull, int armor, Map<String, Integer> wear) {}

    public record RadarContact(
            String defense, String unit, Point at, Double altitude, long lockReady) {}

    public record BatteryReading(double chargeWh, double capacityWh, boolean charging) {}

    public record Systems(
            long time,
            Factory shop,
            Map<String, Equipment> units,
            List<RadarContact> radar,
            Map<String, BatteryReading> batteries) {
        public Systems {
            batteries = batteries == null ? Map.of() : Map.copyOf(batteries);
        }
    }

    public record ArenaContact(
            String id, String team, boolean recoverable, Model model, Double headingRadians,
            Double weaponHeadingRadians, Double weaponElevationRadians, Long lastShotTick) {}

    public record Arena(
            List<ArenaUnit> units,
            List<Pile> piles,
            Center base,
            int baseHealth,
            int baseMaxHealth,
            ArenaWorkshop workshop,
            Systems systems,
            List<ArenaContact> contacts) {
        public Arena(List<ArenaUnit> units, List<Pile> piles) {
            this(units, piles, null, 0, 0, null, null, List.of());
        }
    }
}

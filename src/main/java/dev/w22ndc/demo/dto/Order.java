package dev.w22ndc.demo.dto;

import java.util.List;

/** Wire-independent intentions. Optional payload fields are omitted by the HTTP adapter. */
public sealed interface Order {
    String type();

    record Simple(String type) implements Order {}

    record Target(double x, double y, Double z) {}

    record Move(Target target) implements Order {
        public String type() {
            return "GO";
        }
    }

    record PileAction(String type, long pileId) implements Order {}

    record Turn(double headingRadians) implements Order {
        public String type() {
            return "TURN";
        }
    }

    record Repair(String targetUnitId, List<String> partIds) implements Order {
        public Repair {
            partIds = List.copyOf(partIds);
        }

        public String type() {
            return "REPAIR";
        }
    }

    record Assemble(List<String> partIds) implements Order {
        public Assemble {
            partIds = List.copyOf(partIds);
        }

        public String type() {
            return "ASSEMBLE";
        }
    }

    /** A scanned pile plus one specific serial number. */
    record Take(long pileId, List<String> partIds) implements Order {
        public Take {
            partIds = one(partIds);
        }

        public String type() {
            return "TAKE";
        }
    }

    record PartAction(String type, List<String> partIds) implements Order {
        public PartAction {
            partIds = one(partIds);
        }
    }

    record OnUnit(String type, String targetUnitId) implements Order {}

    record Handoff(String targetUnitId, List<String> partIds) implements Order {
        public Handoff {
            partIds = one(partIds);
        }

        public String type() {
            return "HANDOFF";
        }
    }

    /** Replace a spent magazine on another friendly drone, using the carrier's own cargo. */
    record RearmAlly(String targetUnitId, List<String> partIds) implements Order {
        public RearmAlly {
            if (targetUnitId == null || targetUnitId.isBlank() || targetUnitId.length() > 96)
                throw new IllegalArgumentException("Invalid unit identifier");
            partIds = one(partIds);
        }

        public String type() { return "REARM"; }
    }

    record Materials(String targetUnitId, int metal, int electronics) implements Order {
        public Materials {
            if (metal < 0
                    || electronics < 0
                    || metal > 1_000_000
                    || electronics > 1_000_000
                    || metal + electronics == 0)
                throw new IllegalArgumentException(
                        "Expected 0..1000000 of each material and a non-empty load");
        }

        public String type() {
            return targetUnitId == null ? "LOAD_RAW" : "PASS_RAW";
        }
    }

    record Focus(String targetUnitId, List<String> partIds) implements Order {
        public Focus { partIds = one(partIds); }
        public String type() { return "FIRE"; }
    }

    record Patch(String targetUnitId, Integer points, List<String> partIds, String targetPartId) implements Order {
        public Patch(String targetUnitId, Integer points) { this(targetUnitId, points, null, null); }
        public Patch(String targetUnitId, Integer points, List<String> donor) { this(targetUnitId, points, donor, null); }
        public Patch {
            if (targetPartId != null && (targetPartId.isBlank() || targetPartId.length()>96))
                throw new IllegalArgumentException("Invalid mounted part identifier");
            if (partIds != null) partIds = one(partIds);
            if (points != null && (points < 1 || points > 1_000_000))
                throw new IllegalArgumentException("Invalid repair amount");
        }

        public String type() {
            return "PATCH";
        }
    }

    /** A mounted id removes, a cargo id installs, both together exchange parts. */
    record Refit(String targetUnitId, String targetPartId, List<String> partIds) implements Order {
        public Refit {
            if (targetUnitId == null || targetUnitId.isBlank() || targetUnitId.length() > 96)
                throw new IllegalArgumentException("Invalid unit identifier");
            if (targetPartId != null && (targetPartId.isBlank() || targetPartId.length() > 96))
                throw new IllegalArgumentException("Invalid mounted part identifier");
            if (partIds != null) partIds = one(partIds);
            else if (targetPartId == null) throw new IllegalArgumentException("Missing part identifier");
        }
        public String type() { return "REFIT"; }
    }

    record Salvo(Point target) implements Order {
        public String type() {
            return "SALVO";
        }
    }

    record Project(String type, List<String> partIds) implements Order {
        public Project {
            int required =
                    switch (type) {
                        case "EXTEND", "INSTALL_RECYCLER" -> 7;
                        case "RECYCLE", "FABRICATE" -> 1;
                        default -> throw new IllegalArgumentException("Unknown workshop action");
                    };
            partIds = List.copyOf(partIds);
            if (partIds.size() != required || partIds.stream().distinct().count() != required)
                throw new IllegalArgumentException(
                        "Expected " + required + " distinct identifiers");
        }
    }

    private static List<String> one(List<String> values) {
        if (values.size() != 1) throw new IllegalArgumentException("Expected one part identifier");
        return List.copyOf(values);
    }
}

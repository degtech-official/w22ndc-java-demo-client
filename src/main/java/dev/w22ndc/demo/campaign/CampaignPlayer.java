package dev.w22ndc.demo.campaign;

import dev.w22ndc.demo.GameRoom;
import java.io.IOException;
import java.util.*;
import java.util.function.Consumer;

/** Plays in a single membership. Only a server-confirmed success may advance the objective. */
public final class CampaignPlayer {
    private final Map<String,MissionStrategy> strategies;
    public CampaignPlayer() {
        this(Map.of("recon",new ReconStrategy(),"assembly",new AssemblyStrategy(1),
            "training-range",new RangeStrategy(),"wave-speedlink",new PursuitStrategy(),
            "part-condition",new AssemblyStrategy(3),"recovery",new RecoveryStrategy()));
    }
    public CampaignPlayer(Map<String,MissionStrategy> strategies) { this.strategies = Map.copyOf(strategies); }

    public List<String> play(GameRoom room, Consumer<String> progress) throws IOException, InterruptedException {
        if ("OBSERVER".equals(room.role())) throw new IOException("Campaign control requires a player code");
        var finished = new ArrayList<String>();
        while (true) {
            var state = room.session();
            if (!"campaign".equals(state.mode())) throw new IOException("Expected a campaign room");
            var mission = state.mission();
            if (finished.contains(mission)) throw new IOException("Server did not advance " + mission);
            var strategy = strategies.get(mission);
            if (strategy == null) throw new IOException("No strategy for " + mission);
            if ("RUNNING".equals(state.phase())) {
                progress.accept(mission + " …");
                strategy.play(room);
                state = room.session();
            }
            if (!mission.equals(state.mission()) || !"SUCCEEDED".equals(state.phase()))
                throw new IOException(mission + " ended in " + state.phase());
            progress.accept(mission + " SUCCEEDED");
            finished.add(mission);
            if (room.advance(mission)) return List.copyOf(finished);
        }
    }
}

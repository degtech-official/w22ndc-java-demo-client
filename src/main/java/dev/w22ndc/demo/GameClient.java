package dev.w22ndc.demo;

import java.io.IOException;
import java.util.Locale;
import java.util.UUID;

/** Entry point for the headless SDK. Each GameRoom holds the membership of one player or observer. */
public final class GameClient {
    private final W22ndcClient api;
    public GameClient() { this(W22ndcClient.DEFAULT_SERVER); }
    public GameClient(String server) { api = new W22ndcClient(server); }

    public GameRoom createCampaign() throws IOException, InterruptedException { return createCampaign("recon"); }
    public GameRoom createCampaign(String mission) throws IOException, InterruptedException {
        return new GameRoom(api, api.createCampaign(mission));
    }
    public GameRoom createMatch(String mode, boolean publicRoom) throws IOException, InterruptedException {
        return new GameRoom(api, api.createMatch(mode, publicRoom, false));
    }
    public GameRoom connect(String code) throws IOException, InterruptedException {
        return connect(code, UUID.randomUUID());
    }
    public GameRoom connect(String code, UUID requestId) throws IOException, InterruptedException {
        return connect(code, requestId, null);
    }
    public GameRoom connect(String code, UUID requestId, String playerName) throws IOException, InterruptedException {
        return new GameRoom(api, api.joinRoom(code.strip().toUpperCase(Locale.ROOT), requestId, playerName));
    }

    /** Restore the membership exported by either client, only for this client's configured server. */
    public GameRoom resume(java.io.InputStream file) throws IOException, InterruptedException {
        byte[] bytes = file.readNBytes(4097);
        if (bytes.length > 4096) throw new IOException("Access file exceeds 4096 bytes");
        var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(bytes);
        if (json == null || !api.server().toString().equals(json.path("server").asText()))
            throw new IOException("Access file belongs to a different server");
        var room = new GameRoom(api,W22ndcClient.Room.parse(json));
        room.session(); // Validate the membership before returning it.
        return room;
    }
    public java.util.Map<String,dev.w22ndc.demo.dto.Observation.Price> economy() throws IOException,InterruptedException {
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        return mapper.convertValue(api.economy(), new com.fasterxml.jackson.core.type.TypeReference<java.util.Map<String,dev.w22ndc.demo.dto.Observation.Price>>(){});
    }
}

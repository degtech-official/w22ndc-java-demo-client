package dev.w22ndc.demo.transport;

import com.fasterxml.jackson.databind.JsonNode;
import dev.w22ndc.demo.W22ndcClient.Room;
import java.io.IOException;
import java.net.URI;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/** WaveSpeedlink v3 text. Reads full snapshots and ordered deltas into positions in metres. */
public final class WaveChannel extends SocketChannel {
    public record Position(double x, double y, double z) {}
    public record Aim(double weaponHeadingRadians, double weaponElevationRadians, Long lastShotTick) {}
    public record Frame(long tick, int tickHz, Position self, Position target, String phase, Aim aim) {
        public Frame(long tick, int tickHz, Position self, Position target, String phase) {
            this(tick, tickHz, self, target, phase, null);
        }
    }
    private final StringBuilder fragments = new StringBuilder();
    private final BlockingQueue<JsonNode> packets = new ArrayBlockingQueue<>(128);
    private final Map<Integer, Map<Integer,JsonNode>> groups = new HashMap<>();
    private final String unit;
    private int stream, sequence, request = 1, tickHz;
    private long revision = -1;
    private boolean syncing, linked;
    private WaveChannel(String unit) { this.unit = unit; }

    public static WaveChannel open(URI server, Room access, String unit) throws IOException, InterruptedException {
        var channel = new WaveChannel(unit);
        channel.connect(server, "/api/v2/speedlink", "w22ndc.v3.text");
        try {
            channel.send(JSON.writeValueAsString(List.of(1,1,access.token(),UUID.randomUUID().toString(),access.gameId())));
            return channel;
        } catch (IOException | InterruptedException e) { channel.close(); throw e; }
    }
    @Override public CompletionStage<?> onText(WebSocket ws, CharSequence text, boolean last) {
        fragments.append(text);
        if (last) {
            try {
                if (!packets.offer(JSON.readTree(fragments.toString()))) throw new IOException("WaveSpeedlink receive queue full");
            } catch (IOException e) { failure = e; ws.abort(); }
            fragments.setLength(0);
        }
        ws.request(1);
        return null;
    }
    public void steer(int x, int y, int z) throws IOException, InterruptedException {
        if (Math.abs((long)x)>100 || Math.abs((long)y)>100 || Math.abs((long)z)>100) throw new IllegalArgumentException("Expected -100..100");
        if (linked && stream != 0) send("16 " + stream + " " + (++sequence) + " " + x + " " + y + " " + z);
    }
    public Frame next(Duration timeout) throws IOException, InterruptedException {
        long end = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < end) {
            if (failure != null) throw failure;
            if (closed && packets.isEmpty()) throw new IOException("WaveSpeedlink closed");
            var p = packets.poll(Math.min(TimeUnit.MILLISECONDS.toNanos(200),Math.max(1,end-System.nanoTime())), TimeUnit.NANOSECONDS);
            if (p == null) continue;
            switch (p.path(0).asInt()) {
                case 2 -> {
                    tickHz = p.get(3).asInt();
                    send(JSON.writeValueAsString(List.of(3,++request,unit,1,195,20)));
                }
                case 4 -> { stream = p.get(2).asInt(); linked = true; }
                case 64 -> {
                    if (p.get(1).asInt() != stream) continue;
                    groups.clear();
                    update(p.get(5)); revision = p.get(2).asLong(); syncing = false;
                    return frame(p.get(3).asLong());
                }
                case 65 -> {
                    if (p.get(1).asInt() != stream || syncing) continue;
                    if (p.get(2).asLong() != revision) {
                        syncing = true;
                        send(JSON.writeValueAsString(List.of(66,++request,stream)));
                        continue;
                    }
                    update(p.get(6)); revision = p.get(3).asLong();
                    return frame(p.get(4).asLong());
                }
                case 96 -> {
                    int event = p.get(2).asInt();
                    if (event == 4) return new Frame(0,tickHz,null,null,p.path(4).path(0).asInt()==2 ? "SUCCEEDED" : "FAILED");
                    if (event == 1) { linked = false; groups.clear(); }
                    if (event == 2) linked = true;
                }
                case 127 -> throw new IOException("WaveSpeedlink rejected request: " + p.path(2));
                default -> { /* Other response packets do not carry telemetry. */ }
            }
        }
        throw new IOException("Timed out waiting for WaveSpeedlink telemetry");
    }
    private void update(JsonNode changes) {
        for (var change : changes) {
            var rows = groups.computeIfAbsent(change.get(0).asInt(), k -> new TreeMap<>());
            for (var removed : change.path(2)) rows.remove(removed.asInt());
            for (var row : change.get(1)) rows.put(row.get(0).asInt(), row);
        }
    }
    private Frame frame(long tick) {
        var weapons = groups.get(128);
        Aim aim = null;
        if (linked && weapons != null && !weapons.isEmpty()) {
            var row = weapons.values().iterator().next();
            long fired = row.get(3).asLong();
            aim = new Aim(row.get(1).asLong()/1_000_000d, row.get(2).asLong()/1_000_000d,
                    fired < 0 ? null : fired);
        }
        return new Frame(tick, tickHz, position(1,1), position(2,2), "RUNNING", aim);
    }
    private Position position(int group, int offset) {
        var rows = groups.get(group);
        if (!linked || rows == null || rows.isEmpty()) return null;
        var row = rows.values().iterator().next();
        return new Position(row.get(offset).asDouble()/100, row.get(offset+1).asDouble()/100, row.get(offset+2).asDouble()/100);
    }
}

package dev.w22ndc.demo.transport;

import com.fasterxml.jackson.databind.JsonNode;

import dev.w22ndc.demo.W22ndcClient;
import dev.w22ndc.demo.api.OrderGateway;
import dev.w22ndc.demo.dto.Order;
import dev.w22ndc.demo.dto.OrderResult;

import java.io.IOException;
import java.net.http.WebSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.*;

/**
 * Persistent FFA order socket. No steering lease is taken. One caller at a time correlates
 * acknowledgements by request ID. HTTP supplies the durable result.
 */
public final class WaveOrders extends SocketChannel implements OrderGateway {
    private final StringBuilder fragments = new StringBuilder();
    private final BlockingQueue<JsonNode> acknowledgements = new ArrayBlockingQueue<>(8);
    private final HttpOrders history;
    private long request = 1;

    private WaveOrders(HttpOrders history) {
        this.history = history;
    }

    public static WaveOrders open(W22ndcClient api, W22ndcClient.Room membership)
            throws IOException, InterruptedException {
        var channel = new WaveOrders(new HttpOrders(api, membership));
        channel.connect(api.server(), "/api/v2/speedlink", "w22ndc.v3.text");
        try {
            channel.exchange(
                    List.of(
                            1,
                            1,
                            membership.token(),
                            UUID.randomUUID().toString(),
                            membership.gameId()),
                    2);
            return channel;
        } catch (IOException | InterruptedException e) {
            channel.close();
            throw e;
        }
    }

    @Override
    public CompletionStage<?> onText(WebSocket ws, CharSequence text, boolean last) {
        fragments.append(text);
        if (last) {
            try {
                var message = JSON.readTree(fragments.toString());
                int code = message.path(0).asInt();
                if ((code == 2 || code == 34 || code == 127) && !acknowledgements.offer(message))
                    throw new IOException("WaveSpeedlink acknowledgement queue full");
            } catch (IOException err) {
                failure = err;
                ws.abort();
            }
            fragments.setLength(0);
        }
        ws.request(1);
        return null;
    }

    private long exchange(List<?> packet, int expected) throws IOException, InterruptedException {
        String frame = JSON.writeValueAsString(packet);
        for (int attempt = 0; attempt < 3; attempt++) {
            send(frame);
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
            while (true) {
                if (failure != null) throw failure;
                if (closed && acknowledgements.isEmpty())
                    throw new IOException("Order socket closed");
                if (System.nanoTime() >= end)
                    throw new IOException("Missing acknowledgement for request " + request);
                var ack = acknowledgements.poll(100, TimeUnit.MILLISECONDS);
                if (ack == null) continue;
                int code = ack.path(0).asInt();
                long reply = ack.path(1).asLong();
                if (reply != request && !(code == 127 && reply == 0)) continue;
                if (code == expected) return ack.path(2).asLong();
                int reason = ack.path(2).asInt();
                // Only an explicit rate refusal is safe to retry. Keep the same request ID.
                if (code == 127 && reason == 11 && attempt < 2) {
                    Thread.sleep(Math.clamp(ack.path(3).asLong(), 1, 150) + 2);
                    break;
                }
                if (code == 127 && reason == 12) throw new IOException("COMMAND_CONFLICT");
                throw new IOException(
                        "WaveSpeedlink rejected request " + request + ", code " + reason);
            }
        }
        throw new IOException("ORDER_RATE_LIMIT");
    }

    static List<?> frame(long request, String unit, Order intent) {
        int code =
                switch (intent.type()) {
                    case "GO" -> 1;
                    case "TURN" -> 2;
                    case "FACE_PILE" -> 3;
                    case "INSPECT" -> 7;
                    case "TAKE" -> 8;
                    case "PUT_CARGO" -> 9;
                    case "PUT_GROUND" -> 10;
                    case "HITCH" -> 11;
                    case "DETACH" -> 12;
                    case "DETACH_TRAIN" -> 41;
                    case "UNLOAD" -> 13;
                    case "FIRE" -> 15;
                    case "REPAIR" -> 16;
                    case "REARM" -> 17;
                    case "DROP_CARGO" -> 18;
                    case "DISASSEMBLE" -> 19;
                    case "LOAD_ID" -> 20;
                    case "LOAD_RAW" -> 21;
                    case "HANDOFF" -> 22;
                    case "PASS_RAW" -> 23;
                    case "PATCH" -> 24;
                    case "REFIT" -> 39;
                    case "SWAP_CPU" -> 25;
                    case "BOARD_SWAP" -> 40;
                    case "FLARE" -> 26;
                    case "SERVICE" -> 27;
                    case "TOUCH" -> 28;
                    case "RELEASE" -> 29;
                    case "SALVO" -> 30;
                    case "PULSE" -> 31;
                    case "UNLOAD_RAW" -> 32;
                    case "EXTEND" -> 33;
                    case "INSTALL_RECYCLER" -> 34;
                    case "RECYCLE" -> 35;
                    case "FABRICATE" -> 36;
                    case "ASSEMBLE" -> 37;
                    default ->
                            throw new IllegalArgumentException("Unsupported WaveSpeedlink action");
                };
        var args = new ArrayList<Object>();
        switch (intent) {
            case Order.Simple ignored -> {}
            case Order.Move move -> {
                var t = move.target();
                args.add(Math.round(t.x() * 100));
                args.add(Math.round(t.y() * 100));
                if (t.z() != null) args.add(Math.round(t.z() * 100));
            }
            case Order.PileAction a -> args.add(a.pileId());
            case Order.Take a -> {
                args.add(a.pileId());
                args.addAll(a.partIds());
            }
            case Order.Turn t -> args.add(Math.round(t.headingRadians() * 1000));
            case Order.OnUnit a -> args.add(a.targetUnitId());
            case Order.Salvo a -> {
                args.add(Math.round(a.target().x() * 100));
                args.add(Math.round(a.target().y() * 100));
            }
            case Order.Materials a -> {
                if (a.targetUnitId() != null) args.add(a.targetUnitId());
                args.add(a.metal());
                args.add(a.electronics());
            }
            case Order.Refit a -> {
                args.add(a.targetUnitId());
                args.add(a.targetPartId());
                args.add(a.partIds() == null ? null : a.partIds().getFirst());
            }
            case Order.Patch a -> {
                args.add(a.targetUnitId());
                if (a.points() != null || a.partIds() != null || a.targetPartId() != null) args.add(a.points());
                if (a.partIds() != null) args.addAll(a.partIds());
                if (a.targetPartId() != null) {
                    if (a.partIds() == null) args.add(null);
                    args.add(a.targetPartId());
                }
            }
            case Order.Focus a -> {
                args.add(a.targetUnitId());
                args.addAll(a.partIds());
            }
            case Order.Repair a -> {
                args.add(a.targetUnitId());
                args.addAll(a.partIds());
            }
            case Order.RearmAlly a -> {
                args.add(a.targetUnitId());
                args.addAll(a.partIds());
            }
            case Order.Handoff a -> {
                args.add(a.targetUnitId());
                args.addAll(a.partIds());
            }
            case Order.PartAction a -> args.addAll(a.partIds());
            case Order.Project a -> args.addAll(a.partIds());
            case Order.Assemble a -> args.addAll(a.partIds());
        }
        return List.of(32, request, unit, code, args);
    }

    @Override
    public synchronized long send(String unit, Order action)
            throws IOException, InterruptedException {
        return exchange(frame(++request, unit, action), 34);
    }

    @Override
    public long workshop(Order.Assemble a) throws IOException, InterruptedException {
        return send("workshop", a);
    }

    @Override
    public long project(Order.Project a) throws IOException, InterruptedException {
        return send("workshop", a);
    }

    @Override
    public synchronized void cancelWorkshop(long id) throws IOException, InterruptedException {
        if (id <= 0) throw new IllegalArgumentException("Expected a positive receipt");
        exchange(List.of(32, ++request, "workshop", 38, List.of(id)), 34);
    }

    public synchronized void cancel(String unit) throws IOException, InterruptedException {
        exchange(List.of(33, ++request, unit), 34);
    }

    @Override
    public Optional<OrderResult> result(long id) throws IOException, InterruptedException {
        return history.result(id);
    }
}

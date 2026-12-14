package dev.w22ndc.demo.cli;

import dev.w22ndc.demo.*;
import dev.w22ndc.demo.campaign.CampaignPlayer;
import dev.w22ndc.demo.dto.Point;
import java.io.IOException;
import java.nio.file.*;

public final class Main {
    private Main() {}

    public static void main(String[] args) throws IOException, InterruptedException {
        if (args.length==0) { usage(); return; }
        String command = args[0];
        boolean hasArgument = "join".equals(command) || "resume".equals(command);
        int serverIndex = hasArgument ? 2 : 1;
        if (args.length < serverIndex || args.length > serverIndex+1) { usage(); return; }
        String server = args.length>serverIndex ? args[serverIndex] : W22ndcClient.DEFAULT_SERVER;
        var client = new GameClient(server);
        switch (command) {
            case "--version" -> System.out.println(W22ndcClient.VERSION);
            case "version" -> System.out.println(new W22ndcClient(server).version().toPrettyString());
            case "rooms" -> System.out.println(new W22ndcClient(server).publicRooms().toPrettyString());
            case "recon" -> {
                var room = client.createCampaign();
                observer(room);
                var scout = room.availableUnits().stream().filter(u -> u.locator() && u.supports("GO")).findFirst().orElseThrow();
                var position = room.vehicle(scout.id()).position();
                var result = room.units().move(scout.id(),new Point(position.x()+2,position.y()),null);
                System.out.println(result.require("ARRIVED"));
            }
            case "campaign" -> play(client.createCampaign());
            case "join" -> play(client.connect(args[1]));
            case "resume" -> {
                try (var file = Files.newInputStream(Path.of(args[1]))) { play(client.resume(file)); }
            }
            default -> usage();
        }
    }
    private static void play(GameRoom room) throws IOException, InterruptedException {
        observer(room);
        try (var companion = new JsCompanion()) {
            var completed = new CampaignPlayer(companion::invite).play(room,System.out::println);
            System.out.println("Campaign complete: " + completed.size() + " missions");
        }
    }
    private static void observer(GameRoom room) {
        if (!room.controlCode().isBlank()) System.out.println("Same-side control code: " + room.controlCode());
        System.out.println("Observer code (JavaScript demo): " + room.observationCode());
    }
    private static void usage() {
        System.out.println("W22NDC  /  Java  " + W22ndcClient.VERSION);
        System.out.println("  campaign [server]       Start a campaign");
        System.out.println("  join CODE [server]      Join a room");
        System.out.println("  resume FILE [server]    Restore a session");
        System.out.println("  recon [server]          Start the first mission");
        System.out.println("  rooms [server]          List public rooms");
        System.out.println("  version [server]        Show server information");
        System.out.println("  --version               Print the JAR version");
        System.out.println("  --help                  Show this screen");
        System.out.println();
        System.out.println("Watch a room at " + W22ndcClient.DEFAULT_SERVER + "/play/");
    }
}

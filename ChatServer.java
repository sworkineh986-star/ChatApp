import java.io.IOException;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * Multi-client chat server. The main thread only accepts connections;
 * every accepted client is served by its own ClientHandler thread.
 *
 * Usage: java ChatServer [port]      (default port 5000)
 */
public class ChatServer {
    public static final int DEFAULT_PORT = 5000;
    private static final int MAX_USERS = 50;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    /** Online users by lower-case name. Guarded by "synchronized" on this server. */
    private final Map<String, ClientHandler> clients = new TreeMap<>();

    public static void main(String[] args) {
        int port = DEFAULT_PORT;
        try {
            if (args.length > 0) port = Integer.parseInt(args[0]);
            new ChatServer().start(port);
        } catch (NumberFormatException e) {
            System.err.println("Port must be a number: " + args[0]);
        } catch (IllegalArgumentException e) {
            System.err.println("Port must be between 1 and 65535");
        } catch (IOException e) {
            System.err.println("Server error: " + e.getMessage());
        }
    }

    public void start(int port) throws IOException {
        try (ServerSocket serverSocket = new ServerSocket(port)) {
            log("Chat server started on port " + port);
            printLocalAddresses();
            log("Waiting for clients... (Ctrl+C to stop)");
            while (true) {
                Socket socket = serverSocket.accept();           // blocks until a client connects
                log("New connection from " + socket.getRemoteSocketAddress());
                new Thread(new ClientHandler(socket, this)).start();
            }
        }
    }

    /** Adds a user. Returns null on success, otherwise the reason for refusal. */
    synchronized String register(ClientHandler client) {
        String key = client.getUserName().toLowerCase();
        if (clients.size() >= MAX_USERS) return "The chat room is full";
        if (clients.containsKey(key)) return "That name is already in use";
        clients.put(key, client);
        client.send("OK");
        broadcast("INFO|" + now() + "|" + client.getUserName() + " joined the chat");
        broadcastUserList();
        log(client.getUserName() + " joined. Online: " + clients.size());
        return null;
    }

    /** Removes a user and tells everyone else why they are gone. */
    synchronized void remove(ClientHandler client, String reason) {
        if (!clients.remove(client.getUserName().toLowerCase(), client)) return;
        broadcast("INFO|" + now() + "|" + client.getUserName() + " " + reason);
        broadcastUserList();
        log(client.getUserName() + " " + reason + ". Online: " + clients.size());
    }

    synchronized void chat(ClientHandler sender, String text) {
        broadcast("MSG|" + now() + "|" + sender.getUserName() + "|" + text);
        log(sender.getUserName() + ": " + text);
    }

    private synchronized void broadcast(String line) {
        for (ClientHandler c : clients.values()) c.send(line);
    }

    private synchronized void broadcastUserList() {
        StringBuilder names = new StringBuilder();
        for (ClientHandler c : clients.values()) {
            if (names.length() > 0) names.append(',');
            names.append(c.getUserName());
        }
        broadcast("USERS|" + names);
    }

    static String now() {
        return LocalTime.now().format(TIME);
    }

    static void log(String message) {
        System.out.println("[" + now() + "] " + message);
    }

    /** Shows the addresses other computers on the LAN can use to connect. */
    private void printLocalAddresses() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a.getAddress().length == 4) log("LAN address for clients: " + a.getHostAddress());
                }
            }
        } catch (IOException e) {
            log("Could not list network addresses: " + e.getMessage());
        }
    }
}

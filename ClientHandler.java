import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Serves one client. This thread reads from the socket; a second small thread
 * writes to it, so that one slow client can never freeze the other users.
 */
public class ClientHandler implements Runnable {
    /** Clients send PING every 10 s, so 30 s of silence means the link is dead. */
    private static final int TIMEOUT_MS = 30_000;
    private static final int MAX_MESSAGE = 500;

    private final Socket socket;
    private final ChatServer server;
    private final BlockingQueue<String> outbox = new LinkedBlockingQueue<>(1000);
    private String userName;

    public ClientHandler(Socket socket, ChatServer server) {
        this.socket = socket;
        this.server = server;
    }

    public String getUserName() {
        return userName;
    }

    /** Queues a line for this client. Never blocks the caller. */
    void send(String line) {
        if (!outbox.offer(line)) close();     // client stopped reading: drop it
    }

    @Override
    public void run() {
        Thread writer = null;
        String reason = "lost connection";
        boolean joined = false;
        try (Socket s = socket;
             BufferedReader in = new BufferedReader(
                     new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(
                     new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true)) {

            s.setSoTimeout(TIMEOUT_MS);

            // Step 1: the first line a client sends is its user name.
            String name = in.readLine();
            if (name == null) return;
            name = name.trim();
            if (!name.matches("[\\p{L}\\p{N}_-]{1,20}")) {
                out.println("ERROR|Use 1-20 letters, digits, _ or - for the name");
                return;
            }
            userName = name;

            // Step 2: start the writer thread and join the room.
            writer = new Thread(() -> writeLoop(out));
            writer.start();
            String refusal = server.register(this);
            if (refusal != null) {
                writer.interrupt();
                writer.join();
                out.println("ERROR|" + refusal);
                return;
            }
            joined = true;

            // Step 3: read messages until the client leaves or the link breaks.
            String line;
            while ((line = in.readLine()) != null) {
                if (line.equals("QUIT")) {
                    reason = "left the chat";
                    break;
                } else if (line.equals("PING")) {
                    send("PONG");
                } else if (line.startsWith("MSG|")) {
                    String text = line.substring(4).trim();
                    if (text.length() > MAX_MESSAGE) text = text.substring(0, MAX_MESSAGE);
                    if (!text.isEmpty()) server.chat(this, text);
                }
            }
        } catch (SocketTimeoutException e) {
            reason = "lost connection (timed out)";
        } catch (IOException e) {
            ChatServer.log("Connection error for " + userName + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            // Runs for normal exits AND crashes, so no "ghost" users remain.
            if (joined) server.remove(this, reason);
            if (writer != null) writer.interrupt();
        }
    }

    private void writeLoop(PrintWriter out) {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                out.println(outbox.take());
                if (out.checkError()) {       // PrintWriter hides exceptions; check for them
                    close();                  // wakes the reading thread, which cleans up
                    return;
                }
            }
        } catch (InterruptedException e) {
            // normal shutdown
        }
    }

    private void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
            // already closed
        }
    }
}

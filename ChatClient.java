import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.swing.*;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

/**
 * Swing chat client.
 *
 * Usage: java ChatClient                     (asks for server, port and name)
 *        java ChatClient host port name      (connects immediately)
 */
public class ChatClient {
    private final JFrame frame = new JFrame("Company Chat");
    private final JTextPane chatArea = new JTextPane();
    private final DefaultListModel<String> users = new DefaultListModel<>();
    private final JTextField input = new JTextField();
    private final JButton sendButton = new JButton("Send");
    private final JLabel status = new JLabel("Connecting...");

    /** One background thread for all writes and heartbeats, so the window never freezes. */
    private final ExecutorService sender = Executors.newSingleThreadExecutor();
    private Socket socket;
    private PrintWriter out;
    private String userName;
    private volatile boolean closing;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            String host, port, name;
            if (args.length == 3) {
                host = args[0];
                port = args[1];
                name = args[2];
            } else {
                JTextField h = new JTextField("localhost");
                JTextField p = new JTextField(String.valueOf(ChatServer.DEFAULT_PORT));
                JTextField n = new JTextField();
                JPanel form = new JPanel(new GridLayout(0, 1));
                form.add(new JLabel("Server IP address:"));
                form.add(h);
                form.add(new JLabel("Port:"));
                form.add(p);
                form.add(new JLabel("Your name:"));
                form.add(n);
                if (JOptionPane.showConfirmDialog(null, form, "Join chat",
                        JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
                host = h.getText().trim();
                port = p.getText().trim();
                name = n.getText().trim();
            }
            ChatClient client = new ChatClient();
            client.buildWindow(name);
            new Thread(() -> client.connect(host, port, name), "network-reader").start();
        });
    }

    private void buildWindow(String name) {
        userName = name;
        frame.setTitle("Company Chat - " + name);
        chatArea.setEditable(false);
        chatArea.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));

        JList<String> userList = new JList<>(users);
        JScrollPane userScroll = new JScrollPane(userList);
        userScroll.setBorder(BorderFactory.createTitledBorder("Online"));
        userScroll.setPreferredSize(new Dimension(120, 0));

        JPanel bottom = new JPanel(new BorderLayout(6, 4));
        bottom.add(input, BorderLayout.CENTER);
        bottom.add(sendButton, BorderLayout.EAST);
        bottom.add(status, BorderLayout.SOUTH);
        bottom.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        frame.add(new JScrollPane(chatArea), BorderLayout.CENTER);
        frame.add(userScroll, BorderLayout.EAST);
        frame.add(bottom, BorderLayout.SOUTH);

        setConnected(false);
        input.addActionListener(e -> sendMessage());
        sendButton.addActionListener(e -> sendMessage());
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                quit();
            }
        });
        frame.setSize(520, 400);
        frame.setLocationByPlatform(true);
        frame.setVisible(true);
    }

    /** Runs on the network thread: connect, then keep reading until the link ends. */
    private void connect(String host, String port, String name) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, Integer.parseInt(port)), 5000);
            s.setSoTimeout(30_000);
            socket = s;
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            out = new PrintWriter(
                    new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true);
            out.println(name);

            String reply = in.readLine();
            if (reply == null || !reply.equals("OK")) {
                fail(reply == null ? "Server closed the connection"
                                   : reply.substring(reply.indexOf('|') + 1));
                return;
            }
            SwingUtilities.invokeLater(() -> {
                setConnected(true);
                status.setText("Connected to " + host + ":" + port + " as " + name);
                input.requestFocusInWindow();
            });
            startHeartbeat();

            String line;
            while ((line = in.readLine()) != null) {
                String received = line;
                SwingUtilities.invokeLater(() -> show(received));
            }
            disconnected();
        } catch (IOException e) {
            if (socket == null) fail("Cannot connect to " + host + ":" + port + " (" + e.getMessage() + ")");
            else disconnected();
        } catch (IllegalArgumentException e) {
            fail("Invalid port: " + port);
        }
    }

    private void startHeartbeat() {
        Thread heartbeat = new Thread(() -> {
            try {
                while (!closing && !socket.isClosed()) {
                    TimeUnit.SECONDS.sleep(10);
                    write("PING");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "heartbeat");
        heartbeat.setDaemon(true);
        heartbeat.start();
    }

    private void write(String line) {
        if (!sender.isShutdown()) sender.execute(() -> out.println(line));
    }

    private void sendMessage() {
        String text = input.getText().trim();
        if (text.isEmpty() || !input.isEnabled()) return;
        write("MSG|" + text);
        input.setText("");
    }

    /** Displays one line received from the server. */
    private void show(String line) {
        if (line.startsWith("MSG|")) {
            String[] p = line.split("\\|", 4);       // the text itself may contain '|'
            boolean mine = p[2].equals(userName);
            append("[" + p[1] + "] " + (mine ? "You" : p[2]) + ": " + p[3],
                    mine ? new Color(0, 70, 160) : Color.BLACK, false);
        } else if (line.startsWith("INFO|")) {
            String[] p = line.split("\\|", 3);
            append("[" + p[1] + "] *** " + p[2] + " ***", new Color(0, 120, 60), true);
        } else if (line.startsWith("USERS|")) {
            users.clear();
            for (String u : line.substring(6).split(",")) users.addElement(u);
        }
    }

    private void append(String text, Color color, boolean italic) {
        SimpleAttributeSet style = new SimpleAttributeSet();
        StyleConstants.setForeground(style, color);
        StyleConstants.setItalic(style, italic);
        StyledDocument doc = chatArea.getStyledDocument();
        try {
            doc.insertString(doc.getLength(), text + "\n", style);
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        }
        chatArea.setCaretPosition(doc.getLength());   // auto-scroll
    }

    private void setConnected(boolean connected) {
        input.setEnabled(connected);
        sendButton.setEnabled(connected);
    }

    private void fail(String message) {
        SwingUtilities.invokeLater(() -> {
            status.setText("Not connected");
            JOptionPane.showMessageDialog(frame, message, "Connection failed", JOptionPane.ERROR_MESSAGE);
            frame.dispose();
            sender.shutdown();
        });
    }

    private void disconnected() {
        if (closing) return;
        SwingUtilities.invokeLater(() -> {
            setConnected(false);
            users.clear();
            status.setText("Disconnected");
            append("*** Connection to the server was lost ***", Color.RED, true);
        });
    }

    private void quit() {
        closing = true;
        if (out != null) write("QUIT");
        sender.shutdown();
        try {
            sender.awaitTermination(1, TimeUnit.SECONDS);
            if (socket != null) socket.close();
        } catch (IOException | InterruptedException ignored) {
            // exiting anyway
        }
        frame.dispose();
        System.exit(0);
    }
}

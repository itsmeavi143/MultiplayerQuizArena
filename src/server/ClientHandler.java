package server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.net.SocketException;

/**
 * Dedicated per-client I/O thread handling line-delimited COMMAND|PAYLOAD messages.
 */
public class ClientHandler implements Runnable {

    private final Socket socket;
    private final GameEngine engine;
    private BufferedReader in;
    private PrintWriter out;
    private volatile String playerName;
    private volatile boolean connected = true;

    public ClientHandler(Socket socket, GameEngine engine) {
        this.socket = socket;
        this.engine = engine;
    }

    public String getPlayerName() {
        return playerName;
    }

    /**
     * Sends a formatted protocol message (COMMAND|PAYLOAD) to this client.
     */
    public synchronized void sendMessage(String command, String payload) {
        if (out != null && connected) {
            out.println(command + "|" + payload);
        }
    }

    @Override
    public void run() {
        try {
            in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            out = new PrintWriter(socket.getOutputStream(), true);

            String line;
            while (connected && (line = in.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;

                int delimiterIndex = line.indexOf('|');
                String command = (delimiterIndex == -1) ? line.toUpperCase() : line.substring(0, delimiterIndex).toUpperCase();
                String payload = (delimiterIndex == -1) ? "" : line.substring(delimiterIndex + 1).trim();

                switch (command) {
                    case "JOIN":
                        handleJoin(payload);
                        break;
                    case "ANSWER":
                        if (playerName == null) {
                            sendMessage("INFO", "Please register first using JOIN|<PlayerName>.");
                        } else {
                            engine.handlePlayerAnswer(this, payload);
                        }
                        break;
                    case "QUIT":
                        connected = false;
                        break;
                    default:
                        sendMessage("INFO", "Unknown command: " + command);
                        break;
                }
            }
        } catch (SocketException e) {
            // Client closed terminal abruptly
            System.out.println("[Server] Connection lost with " + (playerName != null ? playerName : socket.getRemoteSocketAddress()));
        } catch (IOException e) {
            System.out.println("[Server] I/O error with client: " + e.getMessage());
        } finally {
            cleanup();
        }
    }

    private void handleJoin(String requestedName) {
        if (playerName != null) {
            sendMessage("INFO", "Already joined as " + playerName);
            return;
        }

        String sanitized = requestedName.replaceAll("[^a-zA-Z0-9_-]", "");
        if (sanitized.isEmpty()) {
            sanitized = "Player";
        }

        this.playerName = engine.registerPlayer(this, sanitized);
        sendMessage("INFO", "Welcome " + playerName + "! Waiting for host to start the match...");
    }

    private void cleanup() {
        connected = false;
        if (playerName != null) {
            engine.removePlayer(this);
        }
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}

package client;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;

/**
 * Java Swing TCP Player Client using a background Socket Reader Thread
 * and the Swing Event Dispatch Thread (EDT) for non-blocking full-duplex gameplay.
 */
public class GameClient {

    private static final String DEFAULT_HOST = "localhost";
    private static final int DEFAULT_PORT = 9090;
    private static final int TURN_SECONDS = 10;

    private JFrame frame;
    private JTextField hostField;
    private JTextField portField;
    private JTextField nameField;
    private JButton connectBtn;

    private JLabel roundStatusLabel;
    private JProgressBar timerBar;
    private JTextArea promptArea;
    private JPanel mcqButtonPanel;
    private JButton[] optionButtons;
    private JTextField answerField;
    private JButton submitBtn;
    private JTextArea feedArea;
    private DefaultListModel<String> leaderboardModel;

    private Socket socket;
    private BufferedReader serverIn;
    private PrintWriter serverOut;
    private volatile boolean connected = false;

    private Timer countdownTimer;
    private int secondsRemaining = TURN_SECONDS;

    public static void main(String[] args) {
        String host = (args.length >= 1) ? args[0] : DEFAULT_HOST;
        int port = (args.length >= 2) ? Integer.parseInt(args[1]) : DEFAULT_PORT;
        String defaultName = (args.length >= 3) ? args[2] : "Player";

        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
        }

        SwingUtilities.invokeLater(() -> launchClientWindow(host, port, defaultName, true));
    }

    /**
     * Opens a new Player UI window. Can be called standalone or from the Server Host dashboard.
     */
    public static void launchClientWindow(String host, int port, String defaultName, boolean exitVmOnClose) {
        GameClient client = new GameClient();
        client.buildUI(host, port, defaultName, exitVmOnClose);
    }

    private void buildUI(String defaultHost, int defaultPort, String defaultName, boolean exitVmOnClose) {
        frame = new JFrame("Multiplayer Quiz & Word-Chain Arena — Player Client");
        frame.setSize(800, 560);
        frame.setLocationByPlatform(true);
        frame.setDefaultCloseOperation(exitVmOnClose ? JFrame.EXIT_ON_CLOSE : JFrame.DISPOSE_ON_CLOSE);
        frame.setLayout(new BorderLayout(10, 10));

        // =====================================================================
        // 1. TOP CONNECTION BAR
        // =====================================================================
        JPanel connectPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        connectPanel.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Color.LIGHT_GRAY));

        hostField = new JTextField(defaultHost, 8);
        portField = new JTextField(String.valueOf(defaultPort), 4);
        nameField = new JTextField(defaultName, 8);
        connectBtn = new JButton("Connect to Server");
        connectBtn.setFont(new Font("SansSerif", Font.BOLD, 12));

        connectPanel.add(new JLabel("Server IP:"));
        connectPanel.add(hostField);
        connectPanel.add(new JLabel("Port:"));
        connectPanel.add(portField);
        connectPanel.add(new JLabel("Player Name:"));
        connectPanel.add(nameField);
        connectPanel.add(connectBtn);

        // =====================================================================
        // 2. CENTER ARENA PANEL (TIMER + PROMPT + INPUT + ACTIVITY FEED)
        // =====================================================================
        JPanel centerPanel = new JPanel(new BorderLayout(8, 8));
        centerPanel.setBorder(BorderFactory.createEmptyBorder(0, 10, 10, 0));

        // 2a. Status & Countdown Timer Bar
        JPanel statusTimerPanel = new JPanel(new BorderLayout(6, 4));
        roundStatusLabel = new JLabel("Not connected — enter your name and click 'Connect to Server'", SwingConstants.LEFT);
        roundStatusLabel.setFont(new Font("SansSerif", Font.BOLD, 14));

        timerBar = new JProgressBar(0, TURN_SECONDS);
        timerBar.setValue(0);
        timerBar.setStringPainted(true);
        timerBar.setString("Timer: Waiting for round");
        timerBar.setFont(new Font("SansSerif", Font.BOLD, 12));
        timerBar.setPreferredSize(new Dimension(0, 24));

        statusTimerPanel.add(roundStatusLabel, BorderLayout.NORTH);
        statusTimerPanel.add(timerBar, BorderLayout.CENTER);

        // 2b. Active Question / Word-Chain Prompt Box + Controls
        JPanel playCardPanel = new JPanel(new BorderLayout(8, 8));

        promptArea = new JTextArea("Connect to the server lobby and wait for the host to start the match.");
        promptArea.setEditable(false);
        promptArea.setLineWrap(true);
        promptArea.setWrapStyleWord(true);
        promptArea.setFont(new Font("SansSerif", Font.BOLD, 15));
        promptArea.setBackground(new Color(245, 248, 255));
        promptArea.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createTitledBorder("Current Challenge / Question"),
            BorderFactory.createEmptyBorder(8, 10, 8, 10)
        ));
        promptArea.setRows(3);

        // Controls container: Quick Multiple-Choice buttons + Text Input bar
        JPanel inputContainer = new JPanel(new BorderLayout(6, 6));

        mcqButtonPanel = new JPanel(new GridLayout(1, 4, 8, 0));
        String[] letters = { "A", "B", "C", "D" };
        optionButtons = new JButton[4];
        for (int i = 0; i < 4; i++) {
            final String choice = letters[i];
            JButton btn = new JButton("Option " + choice);
            btn.setFont(new Font("SansSerif", Font.BOLD, 13));
            btn.setEnabled(false);
            btn.addActionListener(e -> sendAnswer(choice));
            optionButtons[i] = btn;
            mcqButtonPanel.add(btn);
        }
        mcqButtonPanel.setVisible(false); // Shown automatically in Trivia Blitz mode

        JPanel textAnswerRow = new JPanel(new BorderLayout(6, 0));
        answerField = new JTextField();
        answerField.setFont(new Font("SansSerif", Font.PLAIN, 14));
        answerField.setEnabled(false);

        submitBtn = new JButton("Send Answer");
        submitBtn.setFont(new Font("SansSerif", Font.BOLD, 13));
        submitBtn.setEnabled(false);

        JLabel answerHint = new JLabel("Word / Answer: ");
        answerHint.setFont(new Font("SansSerif", Font.BOLD, 13));

        textAnswerRow.add(answerHint, BorderLayout.WEST);
        textAnswerRow.add(answerField, BorderLayout.CENTER);
        textAnswerRow.add(submitBtn, BorderLayout.EAST);

        inputContainer.add(mcqButtonPanel, BorderLayout.NORTH);
        inputContainer.add(textAnswerRow, BorderLayout.SOUTH);

        playCardPanel.add(promptArea, BorderLayout.CENTER);
        playCardPanel.add(inputContainer, BorderLayout.SOUTH);

        // 2c. Live Arena Event Feed
        feedArea = new JTextArea();
        feedArea.setEditable(false);
        feedArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        feedArea.setLineWrap(true);
        feedArea.setWrapStyleWord(true);
        JScrollPane feedScroll = new JScrollPane(feedArea);
        feedScroll.setBorder(BorderFactory.createTitledBorder("Arena Feed"));

        JPanel upperCenter = new JPanel(new BorderLayout(8, 8));
        upperCenter.add(statusTimerPanel, BorderLayout.NORTH);
        upperCenter.add(playCardPanel, BorderLayout.CENTER);

        centerPanel.add(upperCenter, BorderLayout.NORTH);
        centerPanel.add(feedScroll, BorderLayout.CENTER);

        // =====================================================================
        // 3. RIGHT SIDEBAR: LIVE LEADERBOARD
        // =====================================================================
        leaderboardModel = new DefaultListModel<>();
        leaderboardModel.addElement("No scores yet");
        JList<String> leaderboardList = new JList<>(leaderboardModel);
        leaderboardList.setFont(new Font("SansSerif", Font.BOLD, 13));

        JScrollPane leaderboardScroll = new JScrollPane(leaderboardList);
        leaderboardScroll.setPreferredSize(new Dimension(210, 0));
        leaderboardScroll.setBorder(BorderFactory.createTitledBorder("Live Leaderboard"));

        // =====================================================================
        // 4. TIMERS & EVENT LISTENERS
        // =====================================================================
        countdownTimer = new Timer(1000, e -> {
            if (secondsRemaining > 0) {
                secondsRemaining--;
                updateTimerBarDisplay();
            } else {
                countdownTimer.stop();
            }
        });

        connectBtn.addActionListener(e -> {
            if (!connected) {
                connectToServer();
            } else {
                disconnectFromServer();
            }
        });

        submitBtn.addActionListener(e -> sendAnswerFromField());
        answerField.addActionListener(e -> sendAnswerFromField());
        nameField.addActionListener(e -> {
            if (!connected) connectToServer();
        });

        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                disconnectFromServer();
            }
        });

        frame.add(connectPanel, BorderLayout.NORTH);
        frame.add(centerPanel, BorderLayout.CENTER);
        frame.add(leaderboardScroll, BorderLayout.EAST);
        frame.setVisible(true);
    }

    // =========================================================================
    // NETWORK CONNECTION & ASYNCHRONOUS READER THREAD
    // =========================================================================

    private void connectToServer() {
        String host = hostField.getText().trim();
        String playerName = nameField.getText().trim();
        int port;

        try {
            port = Integer.parseInt(portField.getText().trim());
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(frame, "Invalid port number.", "Input Error", JOptionPane.WARNING_MESSAGE);
            return;
        }

        if (playerName.isEmpty()) {
            playerName = "Player";
            nameField.setText(playerName);
        }

        try {
            socket = new Socket(host, port);
            serverIn = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            serverOut = new PrintWriter(socket.getOutputStream(), true);
            connected = true;

            // Update UI controls
            hostField.setEnabled(false);
            portField.setEnabled(false);
            nameField.setEnabled(false);
            connectBtn.setText("Disconnect");
            answerField.setEnabled(true);
            submitBtn.setEnabled(true);
            frame.setTitle("Arena Player: " + playerName + " (" + host + ":" + port + ")");
            roundStatusLabel.setText("Connected to Lobby — Waiting for host to start...");

            // Send JOIN protocol frame
            serverOut.println("JOIN|" + playerName);

            // Dedicated background Reader Thread so network reads never block the Swing UI
            Thread readerThread = new Thread(this::listenToServerLoop, "Client-Socket-Reader");
            readerThread.setDaemon(true);
            readerThread.start();

        } catch (IOException ex) {
            JOptionPane.showMessageDialog(
                frame,
                "Could not connect to " + host + ":" + port + "\nMake sure GameServer is running first!",
                "Connection Failed",
                JOptionPane.ERROR_MESSAGE
            );
        }
    }

    private void disconnectFromServer() {
        countdownTimer.stop();
        if (connected && serverOut != null) {
            serverOut.println("QUIT|Leaving");
        }
        connected = false;
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
        }

        SwingUtilities.invokeLater(() -> {
            hostField.setEnabled(true);
            portField.setEnabled(true);
            nameField.setEnabled(true);
            connectBtn.setText("Connect to Server");
            answerField.setEnabled(false);
            submitBtn.setEnabled(false);
            setOptionButtonsEnabled(false);
            roundStatusLabel.setText("Disconnected from server.");
            timerBar.setValue(0);
            timerBar.setString("Timer: Disconnected");
        });
    }

    private void sendAnswerFromField() {
        String text = answerField.getText().trim();
        if (!text.isEmpty()) {
            sendAnswer(text);
            answerField.setText("");
            answerField.requestFocusInWindow();
        }
    }

    private void sendAnswer(String value) {
        if (connected && serverOut != null) {
            serverOut.println("ANSWER|" + value);
        }
    }

    private void listenToServerLoop() {
        try {
            String line;
            while (connected && (line = serverIn.readLine()) != null) {
                int delimiter = line.indexOf('|');
                String command = (delimiter == -1) ? line : line.substring(0, delimiter);
                String payload = (delimiter == -1) ? "" : line.substring(delimiter + 1);

                SwingUtilities.invokeLater(() -> handleServerFrame(command, payload));
            }
        } catch (IOException e) {
            if (connected) {
                SwingUtilities.invokeLater(() -> appendFeed("[Disconnected] Lost connection to server."));
            }
        } finally {
            if (connected) {
                disconnectFromServer();
            }
        }
    }

    // =========================================================================
    // PROTOCOL FRAME HANDLER (RUNS ON SWING EDT)
    // =========================================================================

    private void handleServerFrame(String command, String payload) {
        switch (command) {
            case "START":
                roundStatusLabel.setText("Round " + payload + " Active!");
                startLocalCountdown();
                break;

            case "PROMPT":
                // Format multiple choice options onto clean lines if present
                String formattedPrompt = payload.replace(" [A]", "\n[A]")
                                                .replace("  [B]", "    [B]")
                                                .replace("  [C]", "    [C]")
                                                .replace("  [D]", "    [D]");
                promptArea.setText(formattedPrompt);

                boolean isMcq = payload.contains("[A]") && payload.contains("[B]");
                mcqButtonPanel.setVisible(isMcq);
                setOptionButtonsEnabled(isMcq);
                answerField.requestFocusInWindow();
                appendFeed(">> " + payload);
                break;

            case "SCORE":
                updateLeaderboard(payload);
                break;

            case "TIMEOUT":
                stopLocalCountdown("Time's up!");
                setOptionButtonsEnabled(false);
                appendFeed("[TIMEOUT] " + payload);
                break;

            case "END":
                stopLocalCountdown("Match Finished");
                setOptionButtonsEnabled(false);
                roundStatusLabel.setText("Match Over! Winner: " + payload);
                promptArea.setText("MATCH OVER!\nWinner: " + payload + "\n\nWaiting for host to start the next match...");
                appendFeed("=== MATCH OVER! Winner: " + payload + " ===");
                break;

            case "INFO":
                appendFeed("[Info] " + payload);
                if (payload.contains("answered fastest") || payload.contains("played valid word")) {
                    stopLocalCountdown("Round complete!");
                    setOptionButtonsEnabled(false);
                }
                break;

            default:
                appendFeed(command + ": " + payload);
                break;
        }
    }

    private void startLocalCountdown() {
        secondsRemaining = TURN_SECONDS;
        updateTimerBarDisplay();
        countdownTimer.restart();
    }

    private void stopLocalCountdown(String message) {
        countdownTimer.stop();
        timerBar.setValue(0);
        timerBar.setString(message);
    }

    private void updateTimerBarDisplay() {
        timerBar.setValue(secondsRemaining);
        timerBar.setString("Time Remaining: " + secondsRemaining + "s");
        if (secondsRemaining <= 3) {
            timerBar.setForeground(new Color(200, 45, 45));
        } else {
            timerBar.setForeground(new Color(35, 130, 75));
        }
    }

    private void setOptionButtonsEnabled(boolean enabled) {
        for (JButton btn : optionButtons) {
            btn.setEnabled(enabled);
        }
    }

    private void updateLeaderboard(String scorePayload) {
        leaderboardModel.clear();
        if (scorePayload == null || scorePayload.trim().isEmpty()) {
            leaderboardModel.addElement("No scores yet");
            return;
        }
        String[] entries = scorePayload.split("\\|");
        for (String entry : entries) {
            leaderboardModel.addElement(entry.trim());
        }
    }

    private void appendFeed(String text) {
        feedArea.append(text + "\n");
        feedArea.setCaretPosition(feedArea.getDocument().getLength());
    }
}

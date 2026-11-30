package server;

import client.GameClient;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.Scanner;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Main TCP ServerSocket listener (port 9090) with a clean Java Swing Host Control Panel
 * (plus --console fallback for headless environments).
 */
public class GameServer {

    public static final int PORT = 9090;
    private static volatile boolean running = true;
    private static int launchedClientCounter = 1;

    public static void main(String[] args) {
        boolean forceConsole = (args.length > 0 && "--console".equalsIgnoreCase(args[0]))
            || GraphicsEnvironment.isHeadless();

        if (forceConsole) {
            runConsoleServer();
        } else {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
            }
            GameEngine engine = new GameEngine(GameEngine.MODE_WORD_CHAIN);
            SwingUtilities.invokeLater(() -> createAndShowServerGUI(engine));
            startSocketAcceptLoop(engine);
        }
    }

    private static void createAndShowServerGUI(GameEngine engine) {
        JFrame frame = new JFrame("Multiplayer Quiz & Word-Chain Server (TCP Port " + PORT + ")");
        frame.setSize(760, 480);
        frame.setLocationRelativeTo(null);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setLayout(new BorderLayout(10, 10));

        // --- TOP CONTROL BAR (2 clean rows so nothing ever gets cut off) ---
        JPanel topPanel = new JPanel(new GridLayout(2, 1, 0, 2));
        topPanel.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Color.LIGHT_GRAY));

        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 6));
        JLabel statusBadge = new JLabel("● Listening on Port " + PORT);
        statusBadge.setFont(new Font("SansSerif", Font.BOLD, 13));
        statusBadge.setForeground(new Color(0, 130, 60));

        JLabel modeLabel = new JLabel("Game Mode:");
        modeLabel.setFont(new Font("SansSerif", Font.PLAIN, 13));

        String[] modes = { "1 - Word-Chain Mode (10s turns)", "2 - Trivia Blitz Mode (10s quiz)" };
        JComboBox<String> modeSelector = new JComboBox<>(modes);
        modeSelector.setFont(new Font("SansSerif", Font.PLAIN, 13));

        row1.add(statusBadge);
        row1.add(modeLabel);
        row1.add(modeSelector);

        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 6));
        JButton spawnClientBtn = new JButton("+ Launch Player Window");
        spawnClientBtn.setFont(new Font("SansSerif", Font.BOLD, 13));
        spawnClientBtn.setToolTipText("Opens a local GameClient window that connects over TCP localhost:9090");

        JButton startMatchBtn = new JButton("Start Match (Need 2+ Players)");
        startMatchBtn.setFont(new Font("SansSerif", Font.BOLD, 13));
        startMatchBtn.setEnabled(false);

        row2.add(spawnClientBtn);
        row2.add(startMatchBtn);

        topPanel.add(row1);
        topPanel.add(row2);

        // --- LEFT PANEL: CONNECTED PLAYERS ---
        DefaultListModel<String> playerListModel = new DefaultListModel<>();
        JList<String> playerList = new JList<>(playerListModel);
        playerList.setFont(new Font("SansSerif", Font.PLAIN, 13));
        JScrollPane playerScroll = new JScrollPane(playerList);
        playerScroll.setPreferredSize(new Dimension(210, 0));
        playerScroll.setBorder(BorderFactory.createTitledBorder("Lobby Players (0)"));

        // --- CENTER PANEL: LIVE SERVER LOG ---
        JTextArea logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);
        JScrollPane logScroll = new JScrollPane(logArea);
        logScroll.setBorder(BorderFactory.createTitledBorder("Server TCP Event Log"));

        logArea.append("[Server] TCP ServerSocket listening on port " + PORT + "\n");
        logArea.append("[Tip] Click '+ Launch Player Window' twice to open 2 players on this PC, then click 'Start Match'!\n\n");

        // --- WIRE LISTENERS ---
        modeSelector.addActionListener(e -> {
            int chosenMode = (modeSelector.getSelectedIndex() == 0)
                ? GameEngine.MODE_WORD_CHAIN
                : GameEngine.MODE_TRIVIA_BLITZ;
            engine.setGameMode(chosenMode);
        });

        startMatchBtn.addActionListener(e -> engine.startGame());

        spawnClientBtn.addActionListener(e -> {
            String suggestedName = "Player" + (launchedClientCounter++);
            SwingUtilities.invokeLater(() -> GameClient.launchClientWindow("localhost", PORT, suggestedName, false));
        });

        engine.setLogListener(msg -> SwingUtilities.invokeLater(() -> {
            logArea.append(msg + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        }));

        engine.setStateListener(() -> SwingUtilities.invokeLater(() -> {
            List<String> names = engine.getConnectedPlayerNames();
            playerListModel.clear();
            for (String name : names) {
                playerListModel.addElement(name);
            }
            playerScroll.setBorder(BorderFactory.createTitledBorder("Lobby Players (" + names.size() + ")"));

            boolean busy = engine.isGameInProgress();
            modeSelector.setEnabled(!busy);
            if (busy) {
                startMatchBtn.setText("Match In Progress...");
                startMatchBtn.setEnabled(false);
            } else if (names.size() >= 2) {
                startMatchBtn.setText("▶ Start Match (" + names.size() + " Players)");
                startMatchBtn.setEnabled(true);
            } else {
                startMatchBtn.setText("Start Match (Need 2+ Players)");
                startMatchBtn.setEnabled(false);
            }
        }));

        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                running = false;
                engine.shutdown();
            }
        });

        frame.add(topPanel, BorderLayout.NORTH);
        frame.add(playerScroll, BorderLayout.WEST);
        frame.add(logScroll, BorderLayout.CENTER);
        frame.setVisible(true);
    }

    private static void startSocketAcceptLoop(GameEngine engine) {
        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            while (running) {
                try {
                    Socket clientSocket = serverSocket.accept();
                    ClientHandler handler = new ClientHandler(clientSocket, engine);
                    new Thread(handler).start();
                } catch (IOException e) {
                    if (running) {
                        System.out.println("[Server] Accept error: " + e.getMessage());
                    }
                }
            }
        } catch (IOException e) {
            System.err.println("[Server] Could not bind to port " + PORT + ": " + e.getMessage());
            javax.swing.JOptionPane.showMessageDialog(
                null,
                "Port " + PORT + " is already in use!\nClose any running GameServer instance and try again.",
                "Server Port Error",
                javax.swing.JOptionPane.ERROR_MESSAGE
            );
            System.exit(1);
        } finally {
            engine.shutdown();
        }
    }

    /**
     * Optional console-only mode (`java -cp bin server.GameServer --console`).
     */
    private static void runConsoleServer() {
        Scanner console = new Scanner(System.in);
        System.out.print("Select Mode (1 = Word-Chain, 2 = Trivia Blitz): ");
        int mode = "2".equals(console.hasNextLine() ? console.nextLine().trim() : "1")
            ? GameEngine.MODE_TRIVIA_BLITZ
            : GameEngine.MODE_WORD_CHAIN;

        GameEngine engine = new GameEngine(mode);
        Thread consoleThread = new Thread(() -> {
            while (running && console.hasNextLine()) {
                String cmd = console.nextLine().trim();
                if ("START".equalsIgnoreCase(cmd)) engine.startGame();
                else if ("QUIT".equalsIgnoreCase(cmd)) System.exit(0);
            }
        });
        consoleThread.setDaemon(true);
        consoleThread.start();

        System.out.println("[Server] Listening on port " + PORT + ". Type START once 2+ clients join.");
        startSocketAcceptLoop(engine);
    }
}

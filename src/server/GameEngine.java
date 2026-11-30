package server;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Core game state manager handling synchronized turn timers, validation, and scoring.
 */
public class GameEngine {

    public static final int MODE_WORD_CHAIN = 1;
    public static final int MODE_TRIVIA_BLITZ = 2;

    private static final int TURN_TIMEOUT_SECONDS = 10;
    private static final int WORD_CHAIN_TOTAL_TURNS = 8;
    private static final int TRIVIA_TOTAL_ROUNDS = 5;

    private volatile int gameMode;
    private final CopyOnWriteArrayList<ClientHandler> clients = new CopyOnWriteArrayList<>();
    private final ConcurrentHashMap<String, Integer> scores = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

    private ScheduledFuture<?> activeTimer;
    private volatile boolean gameInProgress = false;
    private int currentRound = 0;

    // Optional hooks for the Server Swing Dashboard
    private Runnable stateListener;
    private Consumer<String> logListener;

    // Word-Chain state
    private final Set<String> usedWords = ConcurrentHashMap.newKeySet();
    private String currentWord = "";
    private int currentTurnIndex = 0;

    // Trivia Blitz state
    private List<QuestionBank.Question> triviaQuestions = new ArrayList<>();
    private QuestionBank.Question currentQuestion;
    private final AtomicBoolean roundClaimed = new AtomicBoolean(false);

    public GameEngine(int gameMode) {
        this.gameMode = gameMode;
    }

    public synchronized void setGameMode(int mode) {
        if (!gameInProgress) {
            this.gameMode = mode;
            String modeName = (mode == MODE_WORD_CHAIN) ? "Word-Chain Mode" : "Trivia Blitz Mode";
            log("[Host] Switched mode to: " + modeName);
            broadcast("INFO", "Host switched next match mode to: " + modeName);
            notifyStateChanged();
        }
    }

    public int getGameMode() {
        return gameMode;
    }

    public void setStateListener(Runnable stateListener) {
        this.stateListener = stateListener;
    }

    public void setLogListener(Consumer<String> logListener) {
        this.logListener = logListener;
    }

    public int getConnectedPlayerCount() {
        return clients.size();
    }

    public boolean isGameInProgress() {
        return gameInProgress;
    }

    public List<String> getConnectedPlayerNames() {
        List<String> names = new ArrayList<>();
        for (ClientHandler client : clients) {
            if (client.getPlayerName() != null) {
                int pts = scores.getOrDefault(client.getPlayerName(), 0);
                names.add(client.getPlayerName() + " (" + pts + " pts)");
            }
        }
        return names;
    }

    private void log(String message) {
        System.out.println(message);
        if (logListener != null) {
            logListener.accept(message);
        }
    }

    private void notifyStateChanged() {
        if (stateListener != null) {
            stateListener.run();
        }
    }

    /**
     * Registers a new player in the lobby with a unique name.
     */
    public synchronized String registerPlayer(ClientHandler handler, String baseName) {
        String finalName = baseName;
        int suffix = 2;
        while (scores.containsKey(finalName)) {
            finalName = baseName + suffix++;
        }

        scores.put(finalName, 0);
        clients.add(handler);

        log("[Lobby] " + finalName + " joined. Total players: " + clients.size());
        broadcast("INFO", finalName + " joined the lobby! (" + clients.size() + " players connected)");
        notifyStateChanged();
        return finalName;
    }

    /**
     * Gracefully removes a disconnected player and advances the turn if necessary.
     */
    public synchronized void removePlayer(ClientHandler handler) {
        String name = handler.getPlayerName();
        int removedIndex = clients.indexOf(handler);
        clients.remove(handler);
        scores.remove(name);

        log("[Server] " + name + " disconnected. Remaining players: " + clients.size());
        broadcast("INFO", name + " disconnected from the arena.");

        if (!gameInProgress) {
            notifyStateChanged();
            return;
        }

        if (clients.isEmpty()) {
            cancelTimer();
            gameInProgress = false;
            log("[Game] All players disconnected. Match aborted.");
            notifyStateChanged();
            return;
        }

        if (clients.size() == 1) {
            broadcast("INFO", "Only one player left in the arena!");
            endGame();
            return;
        }

        // If the disconnected player held the active turn in Word-Chain mode, move on immediately
        if (gameMode == MODE_WORD_CHAIN && removedIndex != -1) {
            if (removedIndex < currentTurnIndex) {
                currentTurnIndex--;
            } else if (removedIndex == currentTurnIndex) {
                cancelTimer();
                currentTurnIndex = currentTurnIndex % clients.size();
                nextWordChainTurn();
            }
        }
        notifyStateChanged();
    }

    /**
     * Starts the selected match mode once the host clicks Start Match or types START.
     */
    public synchronized void startGame() {
        if (gameInProgress) {
            log("[Server] Match is already running.");
            return;
        }
        if (clients.size() < 2) {
            log("[Lobby] Need at least 2 players to start (currently " + clients.size() + " connected).");
            return;
        }

        scores.clear();
        for (ClientHandler client : clients) {
            scores.put(client.getPlayerName(), 0);
        }
        usedWords.clear();
        currentRound = 0;
        currentTurnIndex = 0;
        gameInProgress = true;
        notifyStateChanged();

        String modeTitle = (gameMode == MODE_WORD_CHAIN) ? "WORD-CHAIN ARENA" : "TRIVIA BLITZ ARENA";
        log("[Game] Starting " + modeTitle + " with " + clients.size() + " players!");
        broadcast("INFO", "=== " + modeTitle + " STARTING NOW! (10s timer per turn) ===");
        broadcastLeaderboard();

        if (gameMode == MODE_WORD_CHAIN) {
            currentWord = QuestionBank.getRandomStarterWord();
            usedWords.add(currentWord);
            broadcast("INFO", "Starter word selected by server: " + currentWord);
            nextWordChainTurn();
        } else {
            triviaQuestions = QuestionBank.getShuffledQuestions(TRIVIA_TOTAL_ROUNDS);
            nextTriviaRound();
        }
    }

    /**
     * Routes incoming ANSWER|<PlayerInput> messages according to the active game mode.
     */
    public synchronized void handlePlayerAnswer(ClientHandler sender, String answer) {
        if (!gameInProgress) {
            sender.sendMessage("INFO", "Match has not started yet. Waiting for host...");
            return;
        }

        if (gameMode == MODE_WORD_CHAIN) {
            processWordChainAnswer(sender, answer);
        } else {
            processTriviaAnswer(sender, answer);
        }
    }

    // =========================================================================
    // MODE 1: WORD-CHAIN LOGIC
    // =========================================================================

    private synchronized void nextWordChainTurn() {
        if (!gameInProgress) return;

        currentRound++;
        if (currentRound > WORD_CHAIN_TOTAL_TURNS || clients.isEmpty()) {
            endGame();
            return;
        }

        currentTurnIndex = currentTurnIndex % clients.size();
        ClientHandler activePlayer = clients.get(currentTurnIndex);
        String activeName = activePlayer.getPlayerName();
        char requiredChar = Character.toUpperCase(currentWord.charAt(currentWord.length() - 1));

        broadcast("START", String.valueOf(currentRound));
        broadcast("PROMPT", "[Turn " + currentRound + "/" + WORD_CHAIN_TOTAL_TURNS + "] Last word: "
            + currentWord + "  |  " + activeName + "'s Turn -> Enter a word starting with '"
            + requiredChar + "'");

        scheduleTurnTimeout(() -> onWordChainTimeout(activeName));
    }

    private synchronized void processWordChainAnswer(ClientHandler sender, String rawWord) {
        ClientHandler expectedPlayer = clients.get(currentTurnIndex);
        if (sender != expectedPlayer) {
            sender.sendMessage("INFO", "Wait for your turn! Currently waiting on " + expectedPlayer.getPlayerName() + ".");
            return;
        }

        String word = rawWord.trim().toUpperCase();
        char requiredChar = Character.toUpperCase(currentWord.charAt(currentWord.length() - 1));

        if (word.length() < 2 || !word.matches("[A-Z]+")) {
            sender.sendMessage("INFO", "Invalid input! Enter letters only (at least 2 letters).");
            return;
        }
        if (word.charAt(0) != requiredChar) {
            sender.sendMessage("INFO", "Rejected! '" + word + "' must start with '" + requiredChar + "'.");
            return;
        }
        if (usedWords.contains(word)) {
            sender.sendMessage("INFO", "Rejected! '" + word + "' was already used in this match.");
            return;
        }

        cancelTimer();
        usedWords.add(word);
        currentWord = word;

        String player = sender.getPlayerName();
        scores.merge(player, 10, Integer::sum);

        log("[Word-Chain] " + player + " played '" + word + "' (+10 pts)");
        broadcast("INFO", player + " played valid word: " + word + " (+10 pts)");
        broadcastLeaderboard();
        notifyStateChanged();

        currentTurnIndex = (currentTurnIndex + 1) % clients.size();
        nextWordChainTurn();
    }

    private synchronized void onWordChainTimeout(String timedOutPlayer) {
        if (!gameInProgress) return;

        log("[Timeout] " + timedOutPlayer + " ran out of time!");
        broadcast("TIMEOUT", timedOutPlayer + " ran out of time (10s expired)!");
        broadcastLeaderboard();

        if (!clients.isEmpty()) {
            currentTurnIndex = (currentTurnIndex + 1) % clients.size();
        }
        nextWordChainTurn();
    }

    // =========================================================================
    // MODE 2: TRIVIA BLITZ LOGIC
    // =========================================================================

    private synchronized void nextTriviaRound() {
        if (!gameInProgress) return;

        currentRound++;
        if (currentRound > triviaQuestions.size() || clients.isEmpty()) {
            endGame();
            return;
        }

        currentQuestion = triviaQuestions.get(currentRound - 1);
        roundClaimed.set(false);

        broadcast("START", String.valueOf(currentRound));
        broadcast("PROMPT", "[Question " + currentRound + "/" + triviaQuestions.size() + "] "
            + currentQuestion.getPrompt());

        scheduleTurnTimeout(this::onTriviaTimeout);
    }

    private synchronized void processTriviaAnswer(ClientHandler sender, String answer) {
        if (roundClaimed.get()) {
            sender.sendMessage("INFO", "Too late! Round already won.");
            return;
        }

        String player = sender.getPlayerName();
        if (!currentQuestion.isCorrect(answer)) {
            sender.sendMessage("INFO", "Wrong answer ('" + answer + "'). Try again!");
            return;
        }

        // Atomic check prevents race conditions if two clients answer simultaneously
        if (roundClaimed.compareAndSet(false, true)) {
            cancelTimer();
            scores.merge(player, 15, Integer::sum);

            log("[Trivia] " + player + " won Round " + currentRound + " (+15 pts)");
            broadcast("INFO", player + " answered fastest! Correct: " + currentQuestion.getDisplayAnswer() + " (+15 pts)");
            broadcastLeaderboard();
            notifyStateChanged();

            schedulePauseBeforeNextRound(this::nextTriviaRound);
        }
    }

    private synchronized void onTriviaTimeout() {
        if (!gameInProgress || !roundClaimed.compareAndSet(false, true)) return;

        log("[Timeout] No correct answer for Round " + currentRound);
        broadcast("TIMEOUT", "Time's up! Correct answer was " + currentQuestion.getDisplayAnswer());
        broadcastLeaderboard();

        schedulePauseBeforeNextRound(this::nextTriviaRound);
    }

    // =========================================================================
    // TIMERS, LEADERBOARD & CLEANUP
    // =========================================================================

    private void scheduleTurnTimeout(Runnable task) {
        cancelTimer();
        activeTimer = scheduler.schedule(task, TURN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    private void schedulePauseBeforeNextRound(Runnable nextStep) {
        activeTimer = scheduler.schedule(nextStep, 2, TimeUnit.SECONDS);
    }

    private void cancelTimer() {
        if (activeTimer != null && !activeTimer.isDone()) {
            activeTimer.cancel(false);
        }
    }

    private void broadcastLeaderboard() {
        broadcast("SCORE", formatLeaderboard());
    }

    private String formatLeaderboard() {
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(scores.entrySet());
        sorted.sort(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder())
            .thenComparing(Map.Entry.comparingByKey()));

        StringBuilder sb = new StringBuilder();
        int rank = 1;
        for (Map.Entry<String, Integer> entry : sorted) {
            if (sb.length() > 0) sb.append(" | ");
            sb.append("#").append(rank++).append(" ").append(entry.getKey())
              .append(": ").append(entry.getValue()).append(" pts");
        }
        return sb.toString();
    }

    private synchronized void endGame() {
        cancelTimer();
        gameInProgress = false;

        broadcastLeaderboard();

        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(scores.entrySet());
        sorted.sort(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder()));

        String winnerSummary = "No Winner";
        if (!sorted.isEmpty()) {
            int topScore = sorted.get(0).getValue();
            List<String> topPlayers = new ArrayList<>();
            for (Map.Entry<String, Integer> entry : sorted) {
                if (entry.getValue() == topScore) {
                    topPlayers.add(entry.getKey());
                }
            }
            if (topPlayers.size() > 1) {
                winnerSummary = "TIE (" + String.join(", ", topPlayers) + " with " + topScore + " pts)";
            } else {
                winnerSummary = topPlayers.get(0) + " (" + topScore + " pts)";
            }
        }

        log("[Game] Match finished! Winner: " + winnerSummary);
        broadcast("END", winnerSummary);
        notifyStateChanged();
    }

    public void broadcast(String command, String payload) {
        for (ClientHandler client : clients) {
            client.sendMessage(command, payload);
        }
    }

    public void shutdown() {
        cancelTimer();
        scheduler.shutdownNow();
        broadcast("INFO", "Server is shutting down.");
    }
}

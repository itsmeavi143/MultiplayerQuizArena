# Multiplayer Word-Chain & Trivia Quiz Arena with Live Leaderboard (Java Swing + TCP)

> **Official Title:** *Multithreaded Real-Time Multiplayer Trivia and Word-Chain Server with Synchronized Turn Timers Using Java TCP Sockets*

A pure Java TCP Socket Programming & Multithreading project (`java.net`, `java.io`, `java.util.concurrent`, `javax.swing`) with **zero external dependencies**. Includes clean **Java Swing GUIs** for both the **Server Host Dashboard** and **Player Clients** so you can run a full multiplayer demo in seconds without juggling multiple terminal windows.

---

## 1. Project Structure

```text
MultiplayerQuizArena/
├── src/
│   ├── server/
│   │   ├── GameServer.java        # TCP ServerSocket (port 9090) + Swing Host Control Panel
│   │   ├── ClientHandler.java     # Per-client socket I/O thread
│   │   ├── GameEngine.java        # 10s ScheduledExecutorService timers, validation & scoring
│   │   └── QuestionBank.java      # Built-in Computer Networks trivia questions & starter words
│   └── client/
│       └── GameClient.java        # Swing Player GUI with visual countdown bar & live leaderboard
├── run-arena.bat                  # One-click Windows compiler & launcher
└── README.md                      # Setup instructions, protocol specification & viva notes
```

---

## 2. Easiest Way to Run (Single Laptop Viva Demo)

### Option A: Double-Click `run-arena.bat` (Windows)
1. Double-click `run-arena.bat` (or run `.\run-arena.bat` in PowerShell/CMD).
2. The **Server Host Dashboard** opens on TCP port `9090`.
3. Click **`+ Launch Player Window`** twice to open two **Player Client** windows (`Player1` and `Player2`).
4. Click **`Connect to Server`** in each player window (you can customize names like `Alice` and `Bob` first).
5. In the Server window, choose **`1 - Word-Chain Mode`** or **`2 - Trivia Blitz Mode`** from the dropdown and click **`▶ Start Match`**!

### Option B: Standard Terminal Commands (Lab / Multi-PC LAN Demo)
```bash
# 1. Compile all classes
javac -d bin src/server/*.java src/client/*.java

# 2. Start the Server GUI
java -cp bin server.GameServer

# 3. (Optional) Launch standalone Player GUI on the same PC or another LAN PC
java -cp bin client.GameClient
```
*(In the Player GUI top bar, enter the host machine's IP address instead of `localhost` when connecting from another computer on the same LAN.)*

---

## 3. Game Modes & UI Features

* **Visual 10-Second Countdown Bar:** Counts down `10s -> 0s` on every turn/question and turns red in the final 3 seconds.
* **Word-Chain Mode:** Server picks a starter word (e.g., `SOCKET`). The active player has 10 seconds to submit an unused word starting with the last letter (`T`). Valid word = **+10 pts**.
* **Trivia Blitz Mode:** Server broadcasts a multiple-choice question to all players simultaneously. Players can click the **`Option A / B / C / D`** buttons directly or type the answer. First correct client within 10 seconds earns **+15 pts**.
* **Live Leaderboard Sidebar:** Automatically updates rankings after every turn or round.

---

## 4. Custom Application-Layer Protocol (`COMMAND|PAYLOAD` over TCP)

| Frame | Direction | Purpose |
| :--- | :--- | :--- |
| `JOIN\|<PlayerName>` | Client -> Server | Registers the player into the game lobby |
| `START\|<RoundNumber>` | Server -> Clients | Announces the start of a turn or round & starts timer |
| `PROMPT\|<Message>` | Server -> Clients | Displays the active word constraint or trivia question |
| `ANSWER\|<PlayerInput>` | Client -> Server | Submits the player's word or clicked quiz option |
| `SCORE\|<LeaderboardString>` | Server -> Clients | Updates the Live Leaderboard sidebar |
| `TIMEOUT\|<Message>` | Server -> Clients | Notifies all clients when the 10-second timer expires |
| `END\|<WinnerSummary>` | Server -> Clients | Announces final winner(s) at the end of the match |
| `INFO\|<Message>` | Server -> Clients | Displays lobby updates and word/answer validation feedback |

---

## 5. Key Computer Networks & Concurrency Concepts for Viva

1. **Full-Duplex Asynchronous TCP + Swing EDT Separation:**
   `GameClient` runs `serverIn.readLine()` on a dedicated background `Client-Socket-Reader` thread and dispatches UI updates via `SwingUtilities.invokeLater(...)`. This ensures incoming `TIMEOUT`, `SCORE`, and `PROMPT` frames appear instantaneously without freezing the GUI or interrupting user typing.
2. **Race Condition Prevention (`AtomicBoolean` & `synchronized`):**
   In Trivia Blitz mode, if two players click the right option within the same millisecond, `roundClaimed.compareAndSet(false, true)` guarantees only the first thread awards points and cancels the timer.
3. **Non-Blocking Server Turn Timers (`ScheduledExecutorService`):**
   `GameEngine` enforces exact 10-second turn limits on a background scheduler thread without blocking `ClientHandler` socket reads, canceling `ScheduledFuture` immediately when a valid answer arrives.
4. **Thread-Safe Collections & Graceful Disconnects:**
   Uses `ConcurrentHashMap` for scores and `CopyOnWriteArrayList` for active client handlers. Closing any player window cleanly sends `QUIT` (or triggers `SocketException` cleanup) and automatically advances the turn if that player held the active turn.

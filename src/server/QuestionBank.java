package server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Built-in repository of Trivia Blitz questions and Word-Chain starter words.
 */
public class QuestionBank {

    public static class Question {
        private final String prompt;
        private final String optionLetter;
        private final String answerWord;

        public Question(String prompt, String optionLetter, String answerWord) {
            this.prompt = prompt;
            this.optionLetter = optionLetter.toUpperCase();
            this.answerWord = answerWord.toUpperCase();
        }

        public String getPrompt() {
            return prompt;
        }

        public String getDisplayAnswer() {
            return "[" + optionLetter + "] " + answerWord;
        }

        public boolean isCorrect(String input) {
            if (input == null) return false;
            String cleaned = input.trim().toUpperCase();
            return cleaned.equals(optionLetter) || cleaned.equals(answerWord);
        }
    }

    private static final String[] STARTER_WORDS = {
        "SOCKET", "NETWORK", "PACKET", "ROUTER", "SERVER", "THREAD", "CLIENT", "STREAM"
    };

    private static final Random RANDOM = new Random();

    public static String getRandomStarterWord() {
        return STARTER_WORDS[RANDOM.nextInt(STARTER_WORDS.length)];
    }

    public static List<Question> getShuffledQuestions(int count) {
        List<Question> bank = new ArrayList<>();

        bank.add(new Question(
            "Which transport-layer protocol provides reliable, connection-oriented delivery? [A] UDP  [B] TCP  [C] IP  [D] ICMP",
            "B", "TCP"
        ));
        bank.add(new Question(
            "What is the default port number for HTTP web traffic? [A] 21  [B] 22  [C] 80  [D] 443",
            "C", "80"
        ));
        bank.add(new Question(
            "Which protocol resolves an IPv4 address to a physical MAC address? [A] DNS  [B] DHCP  [C] ARP  [D] NAT",
            "C", "ARP"
        ));
        bank.add(new Question(
            "How many steps are in the TCP connection establishment handshake? [A] 2  [B] 3  [C] 4  [D] 5",
            "B", "3"
        ));
        bank.add(new Question(
            "Which OSI layer is responsible for logical IP addressing and routing? [A] Data Link  [B] Network  [C] Transport  [D] Session",
            "B", "NETWORK"
        ));
        bank.add(new Question(
            "Which Java class is used on the server side to listen for incoming TCP connections? [A] Socket  [B] DatagramSocket  [C] ServerSocket  [D] InetAddress",
            "C", "SERVERSOCKET"
        ));
        bank.add(new Question(
            "Which service translates human-readable domain names into IP addresses? [A] DNS  [B] FTP  [C] SMTP  [D] SNMP",
            "A", "DNS"
        ));

        Collections.shuffle(bank);
        return bank.subList(0, Math.min(count, bank.size()));
    }
}

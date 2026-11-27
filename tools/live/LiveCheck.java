import java.io.ByteArrayOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.io.Reader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks how Gemini Live handles Nova's "send" actions, on the PC, with your own key, before a change
 * goes on the phone. Run from the project folder:
 *
 *   java tools/live/LiveCheck.java blocking   (the action marked BLOCKING, as the app does now)
 *   java tools/live/LiveCheck.java default    (no behavior set: the model's default)
 *
 * It asks Gemini by text to send your location, holds the phone's answer back for 4 seconds, and reports
 * whether Gemini kept talking meanwhile, then what it said once the answer came. Reads gemini.key from
 * nova-keys.properties and never prints it. Nothing is sent to anyone: the action is only pretended.
 */
public class LiveCheck {
    static final String MODEL = "gemini-3.8-live";
    static final PrintStream out = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);

    public static void main(String[] args) throws Exception {
        String mode = args.length > 0 ? args[0] : "blocking";
        if (!mode.equals("blocking") && !mode.equals("default")) {
            out.println("Usage: java tools/live/LiveCheck.java blocking|default");
            return;
        }
        Properties keys = new Properties();
        try (Reader r = Files.newBufferedReader(Path.of("nova-keys.properties"), StandardCharsets.UTF_8)) {
            keys.load(r);
        }
        String key = keys.getProperty("gemini.key", "").trim();
        if (key.isEmpty()) {
            out.println("No gemini.key in nova-keys.properties");
            return;
        }
        try {
            run(mode, key);
        } catch (Exception e) {
            out.println("Failed: " + String.valueOf(e).replace(key, "***"));
        }
        System.exit(0);
    }

    static void run(String mode, String key) throws Exception {
        BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        CompletableFuture<String> closed = new CompletableFuture<>();
        WebSocket.Listener listener = new WebSocket.Listener() {
            final StringBuilder text = new StringBuilder();
            final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

            @Override
            public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                text.append(data);
                if (last) {
                    messages.add(text.toString());
                    text.setLength(0);
                }
                ws.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last) {
                byte[] b = new byte[data.remaining()];
                data.get(b);
                bytes.write(b, 0, b.length);
                if (last) {
                    messages.add(bytes.toString(StandardCharsets.UTF_8));
                    bytes.reset();
                }
                ws.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket ws, int code, String reason) {
                closed.complete(code + " " + reason);
                return null;
            }

            @Override
            public void onError(WebSocket ws, Throwable error) {
                closed.complete("error: " + error);
            }
        };
        String url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=" + key;
        long start = System.currentTimeMillis();
        WebSocket ws = HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(URI.create(url), listener).get(10, TimeUnit.SECONDS);
        ws.sendText(setup(mode.equals("blocking")), true).get();

        // 1. Does Google accept the setup?
        String m = next(messages, closed, 10_000);
        if (m == null || !m.contains("setupComplete")) {
            out.println("Setup REFUSED (" + mode + "): " + (closed.isDone() ? closed.get() : m));
            return;
        }
        out.println("Setup accepted in " + (System.currentTimeMillis() - start) + " ms (" + mode + ", model " + MODEL + ")");

        // 2. Ask for something to be sent, and wait for the action.
        ws.sendText("{\"clientContent\":{\"turns\":[{\"role\":\"user\",\"parts\":[{\"text\":\"Send my location to Ammu.\"}]}],\"turnComplete\":true}}", true).get();
        long asked = System.currentTimeMillis();
        String callId = null, callName = null, callArgs = null;
        StringBuilder saidBefore = new StringBuilder();
        while (System.currentTimeMillis() - asked < 15_000) {
            m = next(messages, closed, 15_000 - (System.currentTimeMillis() - asked));
            if (m == null) break;
            if (m.contains("\"toolCall\"")) {
                callId = find(m, "\"id\"\\s*:\\s*\"([^\"]+)\"");
                callName = find(m, "\"name\"\\s*:\\s*\"([^\"]+)\"");
                callArgs = find(m, "\"args\"\\s*:\\s*(\\{[^}]*\\})");
                break;
            }
            saidBefore.append(transcripts(m));
            if (turnComplete(m)) break;
        }
        if (callName == null) {
            out.println("Gemini didn't call the action. It said: \"" + saidBefore.toString().trim() + "\"" + (closed.isDone() ? " (closed: " + closed.get() + ")" : ""));
            return;
        }
        out.println("Action " + callName + " " + callArgs + " after " + (System.currentTimeMillis() - asked) + " ms"
            + (saidBefore.length() > 0 ? ", having said \"" + saidBefore.toString().trim() + "\"" : ""));

        // 3. Hold the phone's answer back: does Gemini talk on meanwhile?
        long held = System.currentTimeMillis();
        int audioWhileWaiting = 0;
        StringBuilder saidWhileWaiting = new StringBuilder();
        boolean turnEndedWhileWaiting = false;
        while (System.currentTimeMillis() - held < 4_000) {
            m = next(messages, closed, 4_000 - (System.currentTimeMillis() - held));
            if (m == null) break;
            audioWhileWaiting += count(m, "\"inlineData\"");
            saidWhileWaiting.append(transcripts(m));
            if (turnComplete(m)) turnEndedWhileWaiting = true;
        }
        out.println("While the phone held its answer back (4 s): " + audioWhileWaiting + " pieces of audio"
            + (saidWhileWaiting.length() > 0 ? ", said \"" + saidWhileWaiting.toString().trim() + "\"" : ", silent")
            + (turnEndedWhileWaiting ? ", and ended its turn" : ""));

        // 4. Answer like the phone does, and hear what it does with it.
        String result = "NOT SENT YET. Read this to the user word for word: I'll text your location to Ammu. Then ask \\\"Shall I send it?\\\" "
            + "Only after a clear yes, call share_location again.";
        ws.sendText("{\"toolResponse\":{\"functionResponses\":[{" + (callId != null ? "\"id\":\"" + callId + "\"," : "")
            + "\"name\":\"" + callName + "\",\"response\":{\"result\":\"" + result + "\"}}]}}", true).get();
        long answered = System.currentTimeMillis();
        StringBuilder after = new StringBuilder();
        boolean calledAgain = false;
        while (System.currentTimeMillis() - answered < 15_000) {
            m = next(messages, closed, 15_000 - (System.currentTimeMillis() - answered));
            if (m == null) break;
            if (m.contains("\"toolCall\"")) calledAgain = true;
            after.append(transcripts(m));
            if (turnComplete(m)) break;
        }
        out.println("After the answer, Nova said: \"" + after.toString().trim() + "\"" + (calledAgain ? " and CALLED THE ACTION AGAIN without a yes" : ""));
        if (closed.isDone()) out.println("Session closed: " + closed.get());
        ws.sendClose(WebSocket.NORMAL_CLOSURE, "done");
    }

    static String setup(boolean blocking) {
        return "{\"setup\":{\"model\":\"models/" + MODEL + "\","
            + "\"generationConfig\":{\"responseModalities\":[\"AUDIO\"],\"speechConfig\":{\"voiceConfig\":{\"prebuiltVoiceConfig\":{\"voiceName\":\"Leda\"}}}},"
            + "\"systemInstruction\":{\"parts\":[{\"text\":\"You are Nova, a voice assistant on the user's phone. Sending a text or the user's location "
            + "takes two steps: call the action, read out word for word the exact message and recipient it gives you, ask \\\"Shall I send it?\\\", "
            + "and call it again only after a clear yes. Never say it was sent until the action says so.\"}]},"
            + "\"tools\":[{\"functionDeclarations\":[{\"name\":\"share_location\","
            + "\"description\":\"Text the user's current location (a map link) to a contact. Call it as soon as the user asks: the phone replies with "
            + "the exact words and recipient to read out word for word. Then ask \\\"Shall I send it?\\\" and call it again only after a clear yes.\","
            + "\"parameters\":{\"type\":\"OBJECT\",\"properties\":{\"contact\":{\"type\":\"STRING\",\"description\":\"The contact's name as the user said it\"}},"
            + "\"required\":[\"contact\"]}"
            + (blocking ? ",\"behavior\":\"BLOCKING\"" : "")
            + "}]}],"
            + "\"outputAudioTranscription\":{}}}";
    }

    static String next(BlockingQueue<String> messages, CompletableFuture<String> closed, long waitMs) throws InterruptedException {
        long until = System.currentTimeMillis() + Math.max(0, waitMs);
        while (System.currentTimeMillis() < until) {
            String m = messages.poll(100, TimeUnit.MILLISECONDS);
            if (m != null) return m;
            if (closed.isDone() && messages.isEmpty()) return null;
        }
        return null;
    }

    static boolean turnComplete(String m) {
        return Pattern.compile("\"turnComplete\"\\s*:\\s*true").matcher(m).find();
    }

    static String find(String m, String regex) {
        Matcher x = Pattern.compile(regex).matcher(m);
        return x.find() ? x.group(1) : null;
    }

    static int count(String m, String part) {
        int n = 0;
        for (int i = m.indexOf(part); i >= 0; i = m.indexOf(part, i + 1)) n++;
        return n;
    }

    /** Nova's words in this message (output transcription), unescaped. */
    static String transcripts(String m) {
        StringBuilder said = new StringBuilder();
        Matcher x = Pattern.compile("\"outputTranscription\"\\s*:\\s*\\{[^}]*?\"text\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(m);
        while (x.find()) said.append(unescape(x.group(1)));
        return said.toString();
    }

    static String unescape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) {
                b.append(c);
                continue;
            }
            char n = s.charAt(++i);
            switch (n) {
                case 'n': b.append(' '); break;
                case 't': b.append(' '); break;
                case 'u':
                    if (i + 4 < s.length()) {
                        b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                        i += 4;
                    }
                    break;
                default: b.append(n);
            }
        }
        return b.toString();
    }
}

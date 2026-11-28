import com.k2fsa.sherpa.onnx.*;
import java.nio.file.*;
import java.util.*;

/**
 * Which spellings of the wake phrase catch the user's real "Hey Nova"s without waking up on other speech?
 * Each phrase is tested in its own stream (phrases sharing a start disturb each other otherwise), with a
 * fresh stream per recording, at the app's headset gain (0.5) and the app's settings (1.5 / 0.25).
 * Also runs whole keyword files given as "@file" (the app's list, or a candidate list) in one stream.
 * Args: kwsDir  phrases...(TOKENS=NAME or @keywordsFile)  --pos wav...  --neg wav...
 * Gain: -Dgain=0.5 (default, a headset) or -Dgain=1.0 (the phone's own mic), as the app feeds the detector.
 * Note: createStream adds the given phrases to the keywords file's, so each row is "the app's list plus it".
 */
public class VariantTest {
    // The gain the phone uses before the detector: 0.5 for a headset, 1.0 for the phone's own mic (-Dgain=1.0).
    static final float GAIN = Float.parseFloat(System.getProperty("gain", "0.5"));
    public static void main(String[] a) throws Exception {
        String kws = a[0];
        KeywordSpotter spotter = new KeywordSpotter(new KeywordSpotterConfig.Builder()
            .setFeatureConfig(new FeatureConfig.Builder().setSampleRate(16000).setFeatureDim(80).build())
            .setOnlineModelConfig(new OnlineModelConfig.Builder()
                .setTransducer(new OnlineTransducerModelConfig.Builder()
                    .setEncoder(kws + "/encoder-epoch-12-avg-2-chunk-16-left-64.onnx")
                    .setDecoder(kws + "/decoder-epoch-12-avg-2-chunk-16-left-64.onnx")
                    .setJoiner(kws + "/joiner-epoch-12-avg-2-chunk-16-left-64.onnx").build())
                .setTokens(kws + "/tokens.txt").setModelType("zipformer2").setNumThreads(1).setProvider("cpu").build())
            .setKeywordsFile(kws + "/keywords.txt").setKeywordsScore(1.5f).setKeywordsThreshold(0.25f)
            .setNumTrailingBlanks(1).setMaxActivePaths(Integer.parseInt(System.getProperty("paths", "4"))).build());
        List<String> phrases = new ArrayList<>(), pos = new ArrayList<>(), neg = new ArrayList<>();
        List<String> target = phrases;
        for (int i = 1; i < a.length; i++) {
            if (a[i].equals("--pos")) target = pos; else if (a[i].equals("--neg")) target = neg; else target.add(a[i]);
        }
        StringBuilder head = new StringBuilder(String.format("%-22s", "phrase"));
        for (String p : pos) head.append(String.format("| %-9s", short9(p)));
        head.append("| POS total | NEG false wake-ups");
        System.out.println(head);
        for (String phrase : phrases) {
            String keywords, label;
            if (phrase.startsWith("@")) {
                keywords = String.join("/", Files.readAllLines(Paths.get(phrase.substring(1)), java.nio.charset.StandardCharsets.UTF_8).stream().filter(l -> !l.isBlank()).toList());
                label = Paths.get(phrase.substring(1)).getFileName().toString();
            } else {
                // "^" stands for the model's word-start mark (U+2581), which the Windows command line can't pass.
                keywords = phrase.substring(0, phrase.indexOf('=')).replace("^", "▁").replace('_', ' ') + " @" + phrase.substring(phrase.indexOf('=') + 1);
                label = phrase.substring(phrase.indexOf('=') + 1);
            }
            StringBuilder row = new StringBuilder(String.format("%-22s", label));
            int posTotal = 0, negTotal = 0;
            List<String> negHits = new ArrayList<>();
            for (String p : pos) { int h = hits(spotter, keywords, read(p), null); posTotal += h; row.append(String.format("| %-9s", h)); }
            for (String n : neg) { List<String> where = new ArrayList<>(); int h = hits(spotter, keywords, read(n), where); negTotal += h; for (String w : where) negHits.add(short9(n) + w); }
            row.append(String.format("| %-9d | %d %s", posTotal, negTotal, negHits.isEmpty() ? "" : negHits.toString()));
            System.out.println(row);
        }
        spotter.release();
    }

    static short[] read(String path) throws Exception {
        byte[] b = Files.readAllBytes(Paths.get(path));
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(b, 44, b.length - 44).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        short[] s = new short[(b.length - 44) / 2];
        for (int i = 0; i < s.length; i++) s[i] = bb.getShort();
        return s;
    }

    static String short9(String p) {
        String n = Paths.get(p).getFileName().toString().replace(".wav", "").replace("wake-miss-", "m").replace("wake-", "");
        String dir = Paths.get(p).getParent().getFileName().toString();
        if (n.equals("last")) n = dir.replace("scratchpad", "25nov") + "/last";
        return n.length() > 9 ? n.substring(0, 9) : n;
    }

    static int hits(KeywordSpotter sp, String keywords, short[] s, List<String> where) {
        OnlineStream st = sp.createStream(keywords);
        int n = 0;
        for (int p = 0; p + 1600 <= s.length; p += 1600) {
            float[] x = new float[1600];
            for (int i = 0; i < 1600; i++) x[i] = Math.max(-1f, Math.min(1f, s[p + i] * GAIN / 32768f));
            st.acceptWaveform(x, 16000);
            while (sp.isReady(st)) {
                sp.decode(st);
                String k = sp.getResult(st).getKeyword();
                if (!k.isBlank()) {
                    n++;
                    if (where != null) where.add(String.format("@%.1f=%s", p / 16000.0, k));
                    st.release();
                    st = sp.createStream(keywords); // the phone starts a fresh listener after each hit
                }
            }
        }
        st.release();
        return n;
    }
}

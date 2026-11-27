import com.k2fsa.sherpa.onnx.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/**
 * Runs Nova's detector (her exact keywords.txt and settings) on recorded WAVs the way the phone feeds it,
 * with different input gains, and counts the wake phrases caught in each. KwsTest feeds the raw recording;
 * the phone feeds headset audio at WakeWordListener.HEADSET_GAIN (0.5), so check changes here.
 *
 * Found on 27 Nov 2026: the old automatic gain (up to 6x, changing every 100 ms) missed "Hey Nova" on a
 * clean R-01 helmet recording that every fixed gain caught.
 *
 *   java -cp <sherpa jars>;out GainTest app/src/main/assets/kws wake-last.wav wake-miss-231445.wav ...
 */
public class GainTest {
    interface Gain { float of(int recentPeak); }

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
            .setNumTrailingBlanks(1).setMaxActivePaths(4).build());
        LinkedHashMap<String, Gain> gains = new LinkedHashMap<>();
        gains.put("app: fixed 0.5x", p -> 0.5f);
        gains.put("none (1x)", p -> 1f);
        gains.put("old automatic 1x..6x", p -> clamp(12000f / p, 1f, 6f));
        StringBuilder head = new StringBuilder(String.format("%-26s", "recording"));
        for (String g : gains.keySet()) head.append(String.format(" | %-20s", g));
        System.out.println(head);
        for (int w = 1; w < a.length; w++) {
            short[] s = read(a[w]);
            StringBuilder row = new StringBuilder(String.format("%-26s", Paths.get(a[w]).getFileName()));
            for (Gain g : gains.values()) {
                OnlineStream st = spotter.createStream("");
                List<String> hits = new ArrayList<>();
                int recentPeak = 1;
                for (int p = 0; p + 1600 <= s.length; p += 1600) { // 100 ms at a time, like the phone
                    int peak = 1;
                    for (int i = 0; i < 1600; i++) peak = Math.max(peak, Math.abs((int) s[p + i]));
                    recentPeak = Math.max(peak, (int) (recentPeak * 0.98));
                    float gain = g.of(recentPeak);
                    float[] x = new float[1600];
                    for (int i = 0; i < 1600; i++) x[i] = clamp(s[p + i] * gain / 32768f, -1f, 1f);
                    st.acceptWaveform(x, 16000);
                    while (spotter.isReady(st)) {
                        spotter.decode(st);
                        String k = spotter.getResult(st).getKeyword();
                        if (!k.isBlank()) { hits.add(String.format("%.1fs", p / 16000.0)); spotter.reset(st); }
                    }
                }
                st.release();
                row.append(String.format(" | %-20s", hits.size() + (hits.isEmpty() ? "" : " @" + String.join(",", hits))));
            }
            System.out.println(row);
        }
        spotter.release();
    }

    static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    static short[] read(String path) throws Exception {
        byte[] b = Files.readAllBytes(Paths.get(path));
        ByteBuffer bb = ByteBuffer.wrap(b, 44, b.length - 44).order(ByteOrder.LITTLE_ENDIAN);
        short[] s = new short[(b.length - 44) / 2];
        for (int i = 0; i < s.length; i++) s[i] = bb.getShort();
        return s;
    }
}

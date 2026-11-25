import com.k2fsa.sherpa.onnx.*;
import java.nio.*; import java.nio.file.*; import java.util.*;

/** Runs Nova's wake-word detector on recorded WAVs with different settings. */
public class KwsTest {
  public static void main(String[] a) throws Exception {
    String kws = a[0];
    List<String> lines = Files.readAllLines(Paths.get(kws, "keywords.txt"));
    KeywordSpotterConfig c = new KeywordSpotterConfig.Builder()
        .setFeatureConfig(new FeatureConfig.Builder().setSampleRate(16000).setFeatureDim(80).build())
        .setOnlineModelConfig(new OnlineModelConfig.Builder()
            .setTransducer(new OnlineTransducerModelConfig.Builder()
                .setEncoder(kws + "/encoder-epoch-12-avg-2-chunk-16-left-64.onnx")
                .setDecoder(kws + "/decoder-epoch-12-avg-2-chunk-16-left-64.onnx")
                .setJoiner(kws + "/joiner-epoch-12-avg-2-chunk-16-left-64.onnx").build())
            .setTokens(kws + "/tokens.txt").setModelType("zipformer2").setNumThreads(2).setProvider("cpu").build())
        .setKeywordsFile(kws + "/keywords.txt").setKeywordsScore(1.5f).setKeywordsThreshold(0.25f)
        .setNumTrailingBlanks(1).setMaxActivePaths(4).build();
    KeywordSpotter spotter = new KeywordSpotter(c);
    float[][] settings = { {0f, 0f}, {1.5f, 0.25f}, {1.0f, 0.25f}, {2.0f, 0.25f}, {1.5f, 0.15f}, {1.5f, 0.35f}, {2.0f, 0.2f}, {1.0f, 0.1f} }; // boost, threshold (0 = file defaults)
    for (int w = 1; w < a.length; w++) {
      short[] s = read(a[w]);
      System.out.println("== " + Paths.get(a[w]).getFileName());
      for (float vol : new float[] {1f, 0.5f}) {
        for (float[] st : settings) {
          StringBuilder kw = new StringBuilder();
          for (String l : lines) if (!l.isBlank() && st[0] > 0) kw.append(kw.length() > 0 ? "/" : "").append(l.replace(" @", " :" + st[0] + " #" + st[1] + " @"));
          OnlineStream stream = spotter.createStream(kw.toString());
          List<String> hits = new ArrayList<>();
          int chunk = 1600;
          for (int p = 0; p + chunk <= s.length; p += chunk) {
            float[] x = new float[chunk];
            for (int i = 0; i < chunk; i++) x[i] = Math.max(-1f, Math.min(1f, s[p + i] * vol / 32768f));
            stream.acceptWaveform(x, 16000);
            while (spotter.isReady(stream)) {
              spotter.decode(stream);
              String k = spotter.getResult(stream).getKeyword();
              if (!k.isBlank()) { hits.add(String.format("%.1fs %s", p / 16000.0, k)); spotter.reset(stream); }
            }
          }
          System.out.printf("volume x%.2f  boost %.1f  threshold %.2f  ->  %s%n", vol, st[0], st[1], hits);
          stream.release();
        }
      }
    }
    spotter.release();
  }

  static short[] read(String path) throws Exception {
    byte[] b = Files.readAllBytes(Paths.get(path));
    ByteBuffer bb = ByteBuffer.wrap(b, 44, b.length - 44).order(ByteOrder.LITTLE_ENDIAN);
    short[] s = new short[(b.length - 44) / 2]; for (int i = 0; i < s.length; i++) s[i] = bb.getShort();
    return s;
  }
}

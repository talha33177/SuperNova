import java.io.*; import java.nio.*; import java.nio.file.*;
public class WavCheck {
  public static void main(String[] a) throws Exception {
    byte[] b = Files.readAllBytes(Paths.get(a[0]));
    ByteBuffer bb = ByteBuffer.wrap(b, 44, b.length - 44).order(ByteOrder.LITTLE_ENDIAN);
    int n = (b.length - 44) / 2; short[] s = new short[n]; for (int i = 0; i < n; i++) s[i] = bb.getShort();
    int rate = 16000, win = 1600; // 100 ms
    System.out.println("seconds: " + n / (double) rate);
    StringBuilder levels = new StringBuilder();
    double lowE = 0, highE = 0; int peak = 0;
    for (int w = 0; w + win <= n; w += win) {
      double sum = 0; for (int i = w; i < w + win; i++) { sum += (double) s[i] * s[i]; peak = Math.max(peak, Math.abs(s[i])); }
      double rms = Math.sqrt(sum / win); int db = rms < 1 ? -96 : (int) (20 * Math.log10(rms / 32768));
      levels.append(db).append(' ');
      if (db > -45) { // loud windows: split energy below/above 4 kHz with a 512-point DFT
        int N = 512; for (int k = 1; k < N / 2; k++) { double re = 0, im = 0;
          for (int t = 0; t < N; t++) { double v = s[w + t]; re += v * Math.cos(2 * Math.PI * k * t / N); im -= v * Math.sin(2 * Math.PI * k * t / N); }
          double e = re * re + im * im; if (k * rate / N < 4000) lowE += e; else highE += e; }
      }
    }
    System.out.println("level per 100 ms (dBFS): " + levels);
    System.out.println("peak dBFS: " + (int) (20 * Math.log10(Math.max(1, peak) / 32768.0)));
    System.out.printf("energy above 4 kHz in loud parts: %.3f%%%n", 100 * highE / Math.max(1, lowE + highE));
  }
}

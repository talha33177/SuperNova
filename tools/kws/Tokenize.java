import java.nio.file.*;
import java.util.*;

/** Splits phrases into a SentencePiece model's tokens (unigram or BPE), reading the .model file directly. */
public class Tokenize {
    static List<String> pieces = new ArrayList<>();
    static List<Float> scores = new ArrayList<>();
    static List<Integer> types = new ArrayList<>();
    static int modelType = 1; // 1 = unigram, 2 = BPE
    static byte[] buf; static int pos;

    static long varint() { long r = 0; int s = 0; while (true) { int b = buf[pos++] & 0xff; r |= (long) (b & 0x7f) << s; if (b < 0x80) return r; s += 7; } }

    static void skip(int wt) {
        switch (wt) { case 0 -> varint(); case 1 -> pos += 8; case 2 -> { int n = (int) varint(); pos += n; } case 5 -> pos += 4; default -> throw new RuntimeException("wire type " + wt); }
    }

    public static void main(String[] args) throws Exception {
        buf = Files.readAllBytes(Path.of(args[0])); pos = 0;
        while (pos < buf.length) {
            long tag = varint(); int field = (int) (tag >>> 3), wt = (int) (tag & 7);
            if (field == 1 && wt == 2) {
                int len = (int) varint(); int end = pos + len; String piece = null; float score = 0; int type = 1;
                while (pos < end) {
                    long t = varint(); int f = (int) (t >>> 3), w = (int) (t & 7);
                    if (f == 1 && w == 2) { int n = (int) varint(); piece = new String(buf, pos, n, "UTF-8"); pos += n; }
                    else if (f == 2 && w == 5) { score = Float.intBitsToFloat((buf[pos] & 0xff) | (buf[pos+1] & 0xff) << 8 | (buf[pos+2] & 0xff) << 16 | (buf[pos+3] & 0xff) << 24); pos += 4; }
                    else if (f == 3 && w == 0) type = (int) varint();
                    else skip(w);
                }
                pieces.add(piece); scores.add(score); types.add(type);
            } else if (field == 2 && wt == 2) {
                int len = (int) varint(); int end = pos + len;
                while (pos < end) { long t = varint(); int f = (int) (t >>> 3), w = (int) (t & 7); if (f == 3 && w == 0) modelType = (int) varint(); else skip(w); }
            } else skip(wt);
        }
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < pieces.size(); i++) if (types.get(i) == 1 || types.get(i) == 4) index.put(pieces.get(i), i);
        System.err.println("pieces=" + pieces.size() + " modelType=" + (modelType == 1 ? "unigram" : modelType == 2 ? "bpe" : modelType));
        for (int a = 1; a < args.length; a++) {
            List<String> out = new ArrayList<>();
            for (String word : args[a].toUpperCase().trim().split(" +")) out.addAll(modelType == 2 ? bpe("▁" + word, index) : unigram("▁" + word, index));
            System.out.println(String.join(" ", out) + "\t<- " + args[a]);
        }
    }

    static List<String> unigram(String w, Map<String, Integer> index) {
        int n = w.length(); double[] best = new double[n + 1]; int[] from = new int[n + 1];
        Arrays.fill(best, Double.NEGATIVE_INFINITY); best[0] = 0;
        for (int i = 1; i <= n; i++) for (int j = 0; j < i; j++) {
            Integer id = index.get(w.substring(j, i));
            if (id != null && best[j] > Double.NEGATIVE_INFINITY && best[j] + scores.get(id) > best[i]) { best[i] = best[j] + scores.get(id); from[i] = j; }
        }
        if (best[n] == Double.NEGATIVE_INFINITY) throw new RuntimeException("can't split " + w);
        LinkedList<String> out = new LinkedList<>(); for (int i = n; i > 0; i = from[i]) out.addFirst(w.substring(from[i], i)); return out;
    }

    static List<String> bpe(String w, Map<String, Integer> index) {
        List<String> s = new ArrayList<>(); for (char c : w.toCharArray()) s.add(String.valueOf(c));
        while (true) {
            int bestAt = -1; float bestScore = Float.NEGATIVE_INFINITY;
            for (int i = 0; i + 1 < s.size(); i++) { Integer id = index.get(s.get(i) + s.get(i + 1)); if (id != null && scores.get(id) > bestScore) { bestScore = scores.get(id); bestAt = i; } }
            if (bestAt < 0) return s;
            s.set(bestAt, s.get(bestAt) + s.remove(bestAt + 1));
        }
    }
}

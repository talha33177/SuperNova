import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Nova's supernova, drawn on the PC: the same picture as the app's live shader (SupernovaOrb.kt), line for
 * line, so the launcher icon matches the moving logo. Used to tune the look and to make the icon PNGs.
 *
 *   java tools/logo/SupernovaArt.java preview <dir>   contact sheet of states and moments
 *   java tools/logo/SupernovaArt.java icon app/src/main/res   launcher icon PNGs (mipmap-*dpi)
 *
 * Change the picture here and in SupernovaOrb.kt together, then run "icon" again.
 */
public class SupernovaArt {

    // ---- GLSL-style helpers, so the shader port is mechanical ----

    static float fract(float x) { return x - (float) Math.floor(x); }
    static float mix(float a, float b, float t) { return a + (b - a) * t; }
    static float clamp(float x, float a, float b) { return Math.max(a, Math.min(b, x)); }
    static float smoothstep(float e0, float e1, float x) {
        float t = clamp((x - e0) / (e1 - e0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    static float hx, hy; // hash22's result

    /** Dave Hoskins' hash without sine: stable in 32-bit floats on any GPU. */
    static void hash22(float px, float py) {
        float p3x = fract(px * .1031f), p3y = fract(py * .1030f), p3z = fract(px * .0973f);
        float d = p3x * (p3y + 33.33f) + p3y * (p3z + 33.33f) + p3z * (p3x + 33.33f);
        p3x += d; p3y += d; p3z += d;
        hx = fract((p3x + p3y) * p3z);
        hy = fract((p3x + p3z) * p3y);
    }

    /** A random gradient at a grid corner, never very short: a short one leaves a flat, blobby patch. */
    static float gx, gy;

    static void grad(float ix, float iy) {
        hash22(ix, iy);
        gx = hx * 2f - 1f;
        gy = hy * 2f - 1f;
        float scale = Math.max(1f, 0.5f / (float) Math.sqrt(Math.max(gx * gx + gy * gy, 1e-4f)));
        gx *= scale;
        gy *= scale;
    }

    /** Gradient noise, about -0.7..0.7. */
    static float noise(float x, float y) {
        float ix = (float) Math.floor(x), iy = (float) Math.floor(y);
        float fx = x - ix, fy = y - iy;
        float ux = fx * fx * (3f - 2f * fx), uy = fy * fy * (3f - 2f * fy);
        grad(ix, iy);
        float a = gx * fx + gy * fy;
        grad(ix + 1f, iy);
        float b = gx * (fx - 1f) + gy * fy;
        grad(ix, iy + 1f);
        float c = gx * fx + gy * (fy - 1f);
        grad(ix + 1f, iy + 1f);
        float d = gx * (fx - 1f) + gy * (fy - 1f);
        return mix(mix(a, b, ux), mix(c, d, ux), uy);
    }

    /** Fractal noise, about -0.7..0.7; each octave turned so the grid never shows. */
    static float fbm(float x, float y, int octaves) {
        float sum = 0f, amp = 0.5f;
        for (int i = 0; i < octaves; i++) {
            sum += amp * noise(x, y);
            float nx = 1.6f * x - 1.2f * y, ny = 1.2f * x + 1.6f * y;
            x = nx; y = ny;
            amp *= 0.5f;
        }
        return sum;
    }

    /** How many octaves of fine threads the current size can show (fewer when small, so nothing shimmers). */
    static float detail = 4f;

    /** Thin tangled threads: the noise's zero lines, sharpened, finer threads riding on coarser ones. */
    static float threads(float x, float y, int octaves, float sharp) {
        float sum = 0f, amp = 0.62f, weight = 1f;
        for (int i = 0; i < octaves; i++) {
            float fade = clamp(detail - i + 1f, 0f, 1f);
            if (fade <= 0f) break;
            float n = clamp(1f - Math.abs(noise(x, y)) * sharp, 0f, 1f);
            n = n * n;
            n = n * n;
            sum += n * amp * weight * fade;
            weight = clamp(n * 1.8f, 0.3f, 1f);
            float nx = 1.6f * x - 1.2f * y, ny = 1.2f * x + 1.6f * y;
            x = nx + 3.7f; y = ny - 1.9f;
            amp *= 0.6f;
        }
        return sum;
    }

    static float gauss(float x, float w) { return (float) Math.exp(-(x / w) * (x / w)); }

    // ---- The picture ----

    static final class Look {
        float time = 0f;    // seconds of motion
        float energy = 1f;  // 0 resting, 1 on, 2 listening
        float level = 0f;   // voice loudness now, 0..1
        float radiusPx = 200f;
        boolean disk = true; // a dark round window (the app); false: the full square (the launcher icon)
        float stars = 1f;
        // The launcher icon is drawn to read at 60 dp among bright icons: brighter, bolder threads (less fine
        // detail), the exploded star glowing at the centre, on deep blue space instead of black.
        float bright = 1f;
        float core = 0f;
        float maxDetail = 4f;
        // Launcher icon: the clouds carry on out to the corners instead of fading to dark (no black frame).
        float outer = 0f;
        // Launcher icon: a solid colour behind the round supernova (its soft edge fades into it); null in the app.
        float[] backdrop = null;
        float[] space = {0.012f, 0.020f, 0.030f};
    }

    /** Premultiplied RGBA at unit-disk position (x, y), y down. */
    static float[] shade(float x, float y, Look k) {
        float t = k.time;
        float r0 = (float) Math.sqrt(x * x + y * y); // on the disk, for its edge
        float active = clamp(k.energy - 1f, 0f, 1f);
        float awake = clamp(k.energy, 0f, 1f);
        detail = clamp((float) (Math.log(k.radiusPx / 20f) / Math.log(2)), 0f, k.maxDetail);
        float fine = mix(0.55f, 1f, clamp((k.radiusPx - 20f) / 100f, 0f, 1f)); // wider threads when small

        // The cloud breathes, and swells with the voice (like Siri's orb), all of it at once.
        float swell = 1f + 0.012f * (float) Math.sin(t * 0.9f) + 0.08f * k.level;
        x /= swell;
        y /= swell;
        float r = r0 / swell;

        // The whole cloud turns very slowly; the threads drift through a warped field (the "liquid" motion).
        float ang = t * 0.025f;
        float cs = (float) Math.cos(ang), sn = (float) Math.sin(ang);
        float px = cs * x - sn * y, py = sn * x + cs * y;
        float qx = px * 1.8f, qy = py * 1.8f;
        // Two octaves and a moderate pull: enough to swirl, never enough to fold space back on itself
        // (a fold smears the threads into a flat blob).
        float wx = fbm(qx + 0.3f * t * 0.18f, qy - 1.7f, 2);
        float wy = fbm(qx + 5.2f, qy + 1.3f - 0.3f * t * 0.15f, 2);
        float ux = qx + 0.85f * wx, uy = qy + 0.85f * wy;

        // The shell: a lumpy ring that breathes, and swells with the voice.
        float dx = r > 1e-4f ? x / r : 0f, dy = r > 1e-4f ? y / r : 1f;
        float lump = fbm(dx * 1.4f + 3.1f + t * 0.01f, dy * 1.4f + 7.7f, 2);
        float shellR = 0.58f + 0.14f * lump;
        float shell = gauss(r - shellR, 0.16f);
        float rim = gauss(r - shellR - 0.2f, 0.13f);
        float inside = smoothstep(shellR, shellR * 0.1f, r);
        float edge = k.outer > 0f ? 1f : smoothstep(0.99f, 0.84f, r0);
        float far = k.outer * smoothstep(0.62f, 1.15f, r);

        // Hot gas (X-ray): blue-white threads all round the shell, a coarse body and fine fibres.
        float hot = threads(ux * 2.1f, uy * 2.1f, 5, 3.4f * fine);
        float body = threads(ux * 0.9f + 7f, uy * 0.9f - 3f, 2, 1.8f);
        // Oxygen and sulphur: yellow-green threads in patches.
        // (The slow colour fields are one octave of noise, scaled like two: it costs the phone's GPU half.)
        float patch = smoothstep(-0.12f, 0.3f, 0.56f * noise(px * 1.5f - 4f, py * 1.5f + 6f));
        float warm = threads(ux * 2.7f + 17f, uy * 2.7f - 9f, 4, 5.0f * fine);
        float green = 0.7f * smoothstep(-0.05f, 0.3f, 0.56f * noise(px * 1.2f + 11f, py * 1.2f - 3f));
        // Dust: red and pink wisps outside the shell and a dim haze inside it.
        float dustCloud = smoothstep(-0.2f, 0.35f, fbm(ux * 1.3f - 4f, uy * 1.3f + 2f, 3));
        float dustThreads = threads(ux * 1.7f - 11f, uy * 1.7f + 5f, 4, 2.6f * fine);

        float cr = 0f, cg = 0f, cb = 0f;
        float hotAmt = (hot * 1.75f + body * 0.3f) * (shell + inside * 0.18f + far * 0.35f);
        cr += hotAmt * 0.30f; cg += hotAmt * 0.68f; cb += hotAmt * 1.00f;
        float warmAmt = warm * 1.6f * patch * shell;
        cr += warmAmt * mix(1.00f, 0.50f, green);
        cg += warmAmt * mix(0.72f, 1.00f, green);
        cb += warmAmt * mix(0.14f, 0.22f, green);
        float dust = dustCloud * (0.4f + dustThreads * 1.5f);
        float dustAmt = dust * (rim * 1.5f + shell * 0.6f + inside * 0.3f + far * 1.1f);
        float pink = smoothstep(-0.15f, 0.25f, 0.56f * noise(px * 1.3f + 2f, py * 1.3f + 2f));
        float orange = smoothstep(0.05f, 0.35f, 0.56f * noise(px * 1.1f - 6f, py * 1.1f + 1f)) * (1f - pink);
        cr += dustAmt * 1.00f;
        cg += dustAmt * (mix(0.18f, 0.08f, pink) + 0.32f * orange);
        cb += dustAmt * mix(0.10f, 0.32f, pink);

        // Listening: the hollow inside the shell fills with blue light as you speak (the middle stays darker).
        float bowl = inside * smoothstep(0.1f, 0.95f, r / shellR);
        float glow = bowl * (0.06f * active + 0.5f * k.level);
        cr += glow * 0.32f; cg += glow * 0.42f; cb += glow * 1.0f;

        // The launcher icon only: the star that exploded, glowing at the centre.
        float star0 = k.core * (gauss(r, 0.075f) * 1.8f + gauss(r, 0.24f) * 0.3f);
        cr += star0 * 0.80f; cg += star0 * 0.90f; cb += star0 * 1.0f;

        float exposure = mix(0.55f, 1.0f, awake) * (1f + 0.2f * active + 0.55f * k.level) * k.bright;
        cr *= edge * exposure; cg *= edge * exposure; cb *= edge * exposure;
        cr = 1f - (float) Math.exp(-cr * 1.6f);
        cg = 1f - (float) Math.exp(-cg * 1.6f);
        cb = 1f - (float) Math.exp(-cb * 1.6f);

        // Resting: the colours fade toward grey.
        float lum = 0.3f * cr + 0.55f * cg + 0.15f * cb;
        float sat = mix(0.25f, 1f, awake);
        cr = mix(lum, cr, sat); cg = mix(lum, cg, sat); cb = mix(lum, cb, sat);

        // A few faint stars, mostly where the cloud is thin.
        float gx = (float) Math.floor(x * 18f), gy = (float) Math.floor(y * 18f);
        hash22(gx + 41f, gy + 17f);
        float star = 0f;
        if (hx > 0.955f) {
            float sx = (gx + 0.2f + 0.6f * hy) / 18f, sy = (gy + 0.2f + 0.6f * fract(hx * 7.3f)) / 18f;
            float sd = (float) Math.sqrt((x - sx) * (x - sx) + (y - sy) * (y - sy)) * k.radiusPx;
            float bright = 0.25f + 0.75f * fract(hy * 13.1f);
            star = (float) Math.exp(-sd * sd * 0.8f) * bright * k.stars * smoothstep(30f, 90f, k.radiusPx)
                * (1f - clamp(cr + cg + cb, 0f, 1f));
        }
        cr += star; cg += star; cb += star;

        // Deep space behind it, with a faint teal haze like the telescope picture.
        float bgr = k.space[0], bgg = k.space[1], bgb = k.space[2];
        float teal = smoothstep(-0.1f, 0.5f, 0.56f * noise(x * 1.6f + 20f, y * 1.6f)) * smoothstep(0.35f, 0.95f, r0);
        bgg += teal * 0.040f; bgb += teal * 0.045f;
        if (!k.disk) {
            // The launcher icon: deep space over the whole square (Android cuts the shape).
            cr = bgr + cr * (1f - bgr); cg = bgg + cg * (1f - bgg); cb = bgb + cb * (1f - bgb);
            return new float[] {cr, cg, cb, 1f};
        }
        // The app: the dark fades out toward the edge so the circle melts into what's behind it, the cloud's
        // light drawn over it, and a faint blue glow at the rim (premultiplied, as in the shader).
        float bgA = 1f - smoothstep(0.42f, 0.98f, r0);
        float lightA = clamp(Math.max(cr, Math.max(cg, cb)), 0f, 1f);
        float oR = cr + bgr * bgA * (1f - lightA), oG = cg + bgg * bgA * (1f - lightA), oB = cb + bgb * bgA * (1f - lightA);
        float oA = lightA + bgA * (1f - lightA);
        float haloK = (r0 - 0.9f) / 0.09f;
        float halo = 0.22f * (float) Math.exp(-haloK * haloK);
        oR = 0.30f * halo + oR * (1f - halo);
        oG = 0.55f * halo + oG * (1f - halo);
        oB = 1.0f * halo + oB * (1f - halo);
        oA = halo + oA * (1f - halo);
        float clip = 1f - smoothstep(0.96f, 1f, r0);
        if (k.backdrop != null) {
            float rest = 1f - oA * clip;
            return new float[] {oR * clip + k.backdrop[0] * rest, oG * clip + k.backdrop[1] * rest, oB * clip + k.backdrop[2] * rest, 1f};
        }
        return new float[] {oR * clip, oG * clip, oB * clip, oA * clip};
    }

    /** Renders the art into a square image, art radius = [artRadius] of the half-size. */
    static BufferedImage render(int size, float artRadius, Look k) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        float half = size / 2f;
        k.radiusPx = half * artRadius;
        for (int j = 0; j < size; j++) {
            for (int i = 0; i < size; i++) {
                float x = ((i + 0.5f) - half) / (half * artRadius);
                float y = ((j + 0.5f) - half) / (half * artRadius);
                float[] c = shade(x, y, k);
                float a = clamp(c[3], 0f, 1f);
                int ai = Math.round(a * 255f);
                int ri = 0, gi = 0, bi = 0;
                if (a > 0f) {
                    ri = Math.round(clamp(c[0] / a, 0f, 1f) * 255f);
                    gi = Math.round(clamp(c[1] / a, 0f, 1f) * 255f);
                    bi = Math.round(clamp(c[2] / a, 0f, 1f) * 255f);
                }
                img.setRGB(i, j, (ai << 24) | (ri << 16) | (gi << 8) | bi);
            }
        }
        return img;
    }

    public static void main(String[] args) throws Exception {
        String mode = args.length > 0 ? args[0] : "preview";
        File out = new File(args.length > 1 ? args[1] : "build/logo");
        out.mkdirs();
        if (mode.equals("preview")) {
            int cell = 360;
            String[] labels = {"off", "on t=0", "on t=6", "listening", "voice 0.5", "voice 1.0"};
            Look[] looks = new Look[6];
            for (int i = 0; i < 6; i++) looks[i] = new Look();
            looks[0].energy = 0f;
            looks[2].time = 6f;
            looks[3].energy = 2f; looks[3].time = 3f;
            looks[4].energy = 2f; looks[4].time = 3f; looks[4].level = 0.5f;
            looks[5].energy = 2f; looks[5].time = 3f; looks[5].level = 1f;
            Color[] backs = {new Color(0x0E, 0x0E, 0x10), new Color(0xF4, 0xF3, 0xEF)};
            BufferedImage sheet = new BufferedImage(cell * 3, cell * 4 + 300, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = sheet.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            for (int row = 0; row < 4; row++) {
                for (int col = 0; col < 3; col++) {
                    int i = (row % 2) * 3 + col;
                    Color back = backs[row / 2];
                    g.setColor(back);
                    g.fillRect(col * cell, row * cell, cell, cell);
                    BufferedImage orb = render(cell - 40, 1f, looks[i]);
                    g.drawImage(orb, col * cell + 20, row * cell + 20, null);
                    g.setColor(row / 2 == 0 ? Color.LIGHT_GRAY : Color.DARK_GRAY);
                    g.drawString(labels[i], col * cell + 8, row * cell + 14);
                }
            }
            // The sizes the app uses on a ~2.6x phone: 18, 20, 44, 84 and 140 dp.
            int[] sizes = {47, 52, 115, 220, 366};
            for (int half = 0; half < 2; half++) {
                g.setColor(backs[half]);
                g.fillRect(half * cell * 3 / 2, cell * 4, cell * 3 / 2, 300);
            }
            for (int half = 0; half < 2; half++) {
                int xPos = half * cell * 3 / 2 + 12;
                for (int s = 0; s < 4; s++) {
                    Look k = new Look();
                    k.time = 2f;
                    BufferedImage orb = render(sizes[s], 1f, k);
                    g.drawImage(orb, xPos, cell * 4 + 150 - sizes[s] / 2, null);
                    xPos += sizes[s] + 18;
                }
            }
            g.dispose();
            ImageIO.write(sheet, "png", new File(out, "sheet.png"));
            Look big = new Look();
            big.time = 2f;
            ImageIO.write(render(720, 1f, big), "png", new File(out, "big.png"));
            System.out.println("wrote " + new File(out, "sheet.png") + " and big.png");
        } else if (mode.equals("icon")) {
            String[] dirs = {"mipmap-mdpi", "mipmap-hdpi", "mipmap-xhdpi", "mipmap-xxhdpi", "mipmap-xxxhdpi"};
            float[] scale = {1f, 1.5f, 2f, 3f, 4f};
            for (int i = 0; i < dirs.length; i++) {
                File dir = new File(out, dirs[i]);
                dir.mkdirs();
                ImageIO.write(icon(Math.round(108 * scale[i])), "png", new File(dir, "ic_launcher_foreground.png"));
            }
            System.out.println("wrote the launcher icon into " + out);
        } else if (mode.equals("icon-preview")) {
            // icon-preview <out dir> <screenshot> <x> <y> <size>: the icon as a launcher shows it (a rounded
            // square of the middle 72 of its 108 dp), pasted over the screenshot at x, y, size pixels across.
            BufferedImage shot = ImageIO.read(new File(args[2]));
            int x0 = Integer.parseInt(args[3]), y0 = Integer.parseInt(args[4]), visible = Integer.parseInt(args[5]);
            int full = Math.round(visible * 108f / 72f);
            BufferedImage layer = icon(full);
            int off = (full - visible) / 2;
            for (int j = 0; j < visible; j++) {
                for (int i = 0; i < visible; i++) {
                    float u = Math.abs((i + 0.5f) / visible * 2f - 1f), v = Math.abs((j + 0.5f) / visible * 2f - 1f);
                    float d = (float) Math.pow(Math.pow(u, 4.5) + Math.pow(v, 4.5), 1 / 4.5); // a squircle, like One UI's
                    float a = clamp((1f - d) * visible / 2f + 0.5f, 0f, 1f);
                    if (a <= 0f) continue;
                    int src = layer.getRGB(off + i, off + j), dst = shot.getRGB(x0 + i, y0 + j);
                    int r = Math.round(((src >> 16) & 255) * a + ((dst >> 16) & 255) * (1 - a));
                    int g = Math.round(((src >> 8) & 255) * a + ((dst >> 8) & 255) * (1 - a));
                    int b = Math.round((src & 255) * a + (dst & 255) * (1 - a));
                    shot.setRGB(x0 + i, y0 + j, 0xFF000000 | (r << 16) | (g << 8) | b);
                }
            }
            ImageIO.write(shot, "png", new File(out, "icon-preview.png"));
            System.out.println("wrote " + new File(out, "icon-preview.png"));
        }
    }

    /**
     * The launcher icon's 108 dp layer at [size] pixels: the round supernova in the middle of a deep blue
     * square, its edge fading softly into the blue (no black ring), drawn brighter and bolder than in the
     * app, with the exploded star glowing at its centre, so it reads at 60 dp among other icons.
     */
    static BufferedImage icon(int size) {
        Look k = new Look();
        k.time = 2f; // the moment the app's mark starts from, so icon and app match
        k.disk = true;
        k.stars = 0.7f;
        k.bright = 1.35f;
        k.core = 1f;
        k.maxDetail = 2.6f;
        k.space = new float[] {0.020f, 0.045f, 0.120f}; // the inside: a darker shade of the blue
        k.backdrop = ICON_BLUE;
        // The supernova is 60 dp across inside the 108 dp layer, so deep blue shows all round it within the
        // 66-72 dp a launcher shows.
        return render(size, 30f / 54f, k);
    }

    /** The icon's deep blue (#0D296B, also res/drawable/ic_launcher_background.xml). */
    static final float[] ICON_BLUE = {0x0D / 255f, 0x29 / 255f, 0x6B / 255f};
}

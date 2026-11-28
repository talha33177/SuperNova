package com.supernova.assistant.ui

import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.supernova.assistant.R
import com.supernova.assistant.core.VoiceLevel

/** What Nova is doing, for her mark. */
enum class NovaState { OFF, ON, LISTENING }

/**
 * Nova's mark: a supernova (after the telescope pictures of Cassiopeia A) in a dark round window. While
 * she's on, it drifts and breathes; in a conversation it flows faster, and it swells and lights up with
 * the voice, yours or hers, the way Siri's orb does. Off, it goes grey and still.
 *
 * Drawn live on the GPU (Android 13+), and only moving while it's on screen. Older phones get the still
 * picture from the launcher icon. [still] keeps a small mark from moving; [voice] fixes the voice level
 * for previews and screenshots, which also hold still.
 */
@Composable
fun NovaMark(state: NovaState, size: Dp, modifier: Modifier = Modifier, still: Boolean = false, voice: Float? = null) {
    // The live picture needs the GPU: Android 13+ and a window drawn in hardware (an app's always is; a
    // software canvas would refuse the shader, so anything drawn in software gets the still picture).
    if (Build.VERSION.SDK_INT >= 33 && LocalView.current.isHardwareAccelerated) {
        LiveSupernova(state, size, modifier, still, voice)
    } else {
        StillSupernova(state, size, modifier)
    }
}

/** Where the cloud starts: the same moment as the launcher icon (tools/logo/SupernovaArt.java), so they match. */
private const val START_TIME = 2f

@RequiresApi(33)
@Composable
private fun LiveSupernova(state: NovaState, size: Dp, modifier: Modifier, still: Boolean, voice: Float?) {
    val shader = remember {
        runCatching { RuntimeShader(SUPERNOVA) }
            .onFailure { Log.e("NovaMark", "The supernova shader didn't compile", it) }
            .getOrNull()
    }
    if (shader == null) {
        StillSupernova(state, size, modifier)
        return
    }
    val brush = remember(shader) { ShaderBrush(shader) }
    val energy by animateFloatAsState(
        when (state) {
            NovaState.OFF -> 0f
            NovaState.ON -> 1f
            NovaState.LISTENING -> 2f
        },
        tween(900),
        label = "energy",
    )
    // How fast time runs for the cloud: a slow drift while she waits, a quicker flow in a conversation,
    // quicker still while someone speaks. Time is a running total, so a change of pace never jumps.
    val pace by animateFloatAsState(
        when (state) {
            NovaState.OFF -> 0f
            NovaState.ON -> 0.9f
            NovaState.LISTENING -> 3f
        },
        tween(900),
        label = "pace",
    )
    // What's drawn; it only changes on the frames that are drawn.
    var time by remember { mutableFloatStateOf(START_TIME) }
    var level by remember { mutableFloatStateOf(voice ?: 0f) }
    val waiting by rememberUpdatedState(state == NovaState.ON)
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val moving = !still && !LocalInspectionMode.current && state != NovaState.OFF && lifecycle.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(moving) {
        if (!moving) {
            level = voice ?: 0f
            return@LaunchedEffect
        }
        var last = 0L
        var clock = time
        var heard = level
        var frame = 0
        while (true) {
            withFrameNanos { now ->
                val seconds = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.1f)
                last = now
                val target = voice ?: VoiceLevel.now()
                // Quick to rise with each syllable, slower to settle, like a level meter.
                heard += (target - heard) * if (target > heard) 0.4f else 0.1f
                clock += seconds * (pace + 2.5f * heard)
                // Waiting in quiet, the cloud only drifts: every other frame (30 a second) is plenty, at half the work.
                frame++
                if (!(waiting && heard < 0.02f) || frame % 2 == 0) {
                    time = clock
                    level = heard
                }
            }
        }
    }
    // Drawn straight onto the screen at full resolution.
    Canvas(modifier.size(size)) {
        // Something drawing the screen in software (some phones' scrolling screenshots) would get an error
        // from the shader: it gets nothing instead.
        if (!drawContext.canvas.nativeCanvas.isHardwareAccelerated) return@Canvas
        shader.setFloatUniform("iSize", this.size.width, this.size.height)
        shader.setFloatUniform("iTime", time)
        shader.setFloatUniform("iEnergy", energy)
        shader.setFloatUniform("iLevel", level)
        drawRect(brush)
    }
}

/** The launcher icon's picture in a circle: its supernova is 68 of its 108 dp, so it's drawn larger. */
@Composable
private fun StillSupernova(state: NovaState, size: Dp, modifier: Modifier) {
    Box(modifier.size(size).clip(CircleShape), contentAlignment = Alignment.Center) {
        Image(
            painterResource(R.mipmap.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.requiredSize(size * (108f / 68f)),
            colorFilter = if (state == NovaState.OFF) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.25f) }) else null,
        )
    }
}

/**
 * The supernova, per pixel (AGSL). The same picture as tools/logo/SupernovaArt.java, line for line, so
 * change both together. Layers, like the real telescope composites: blue-white threads of hot gas around
 * the shell, yellow-green threads in patches, red and pink dust outside it, all drifting through a gently
 * warped field; then the voice's glow, a soft exposure, a few stars and a deep-space background.
 */
private const val SUPERNOVA = """
uniform float2 iSize;
uniform float iTime;
uniform float iEnergy;
uniform float iLevel;

float2 hash22(float2 p) {
    float3 p3 = fract(float3(p.x * 0.1031, p.y * 0.1030, p.x * 0.0973));
    p3 += dot(p3, p3.yzx + 33.33);
    return fract(float2((p3.x + p3.y) * p3.z, (p3.x + p3.z) * p3.y));
}

float2 grad(float2 i) {
    float2 g = hash22(i) * 2.0 - 1.0;
    return g * max(1.0, 0.5 * inversesqrt(max(dot(g, g), 0.0001)));
}

float noise(float2 p) {
    float2 i = floor(p);
    float2 f = p - i;
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = dot(grad(i), f);
    float b = dot(grad(i + float2(1.0, 0.0)), f - float2(1.0, 0.0));
    float c = dot(grad(i + float2(0.0, 1.0)), f - float2(0.0, 1.0));
    float d = dot(grad(i + float2(1.0, 1.0)), f - float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm(float2 p, int octaves) {
    float sum = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 4; i++) {
        if (i >= octaves) { break; }
        sum += amp * noise(p);
        p = float2(1.6 * p.x - 1.2 * p.y, 1.2 * p.x + 1.6 * p.y);
        amp *= 0.5;
    }
    return sum;
}

float threads(float2 p, int octaves, float sharp, float detail) {
    float sum = 0.0;
    float amp = 0.62;
    float weight = 1.0;
    for (int i = 0; i < 5; i++) {
        float fade = clamp(detail - float(i) + 1.0, 0.0, 1.0);
        if (i >= octaves || fade <= 0.0) { break; }
        float n = clamp(1.0 - abs(noise(p)) * sharp, 0.0, 1.0);
        n = n * n;
        n = n * n;
        sum += n * amp * weight * fade;
        weight = clamp(n * 1.8, 0.3, 1.0);
        p = float2(1.6 * p.x - 1.2 * p.y + 3.7, 1.2 * p.x + 1.6 * p.y - 1.9);
        amp *= 0.6;
    }
    return sum;
}

float gauss(float x, float w) {
    float k = x / w;
    return exp(-k * k);
}

half4 main(float2 fragCoord) {
    float radiusPx = 0.5 * min(iSize.x, iSize.y);
    float2 xy = (fragCoord - 0.5 * iSize) / radiusPx;
    float t = iTime;
    float r0 = length(xy);
    // No early "return" for the corners outside the circle: with one, the Galaxy M62 (Android 13) drew
    // nothing at all, measured 28 Nov. The circle's edge (a, at the end) makes the corners clear instead.
    float active = clamp(iEnergy - 1.0, 0.0, 1.0);
    float awake = clamp(iEnergy, 0.0, 1.0);
    float detail = clamp(log2(radiusPx / 20.0), 0.0, 4.0);
    float fine = mix(0.55, 1.0, clamp((radiusPx - 20.0) / 100.0, 0.0, 1.0));

    float swell = 1.0 + 0.012 * sin(t * 0.9) + 0.08 * iLevel;
    float2 p0 = xy / swell;
    float r = r0 / swell;

    float ang = t * 0.025;
    float cs = cos(ang);
    float sn = sin(ang);
    float2 p = float2(cs * p0.x - sn * p0.y, sn * p0.x + cs * p0.y);
    float2 q = p * 1.8;
    float2 w = float2(fbm(q + float2(0.054 * t, -1.7), 2), fbm(q + float2(5.2, 1.3 - 0.045 * t), 2));
    float2 u = q + 0.85 * w;

    float2 dir = r > 0.0001 ? p0 / r : float2(0.0, 1.0);
    float lump = fbm(dir * 1.4 + float2(3.1 + t * 0.01, 7.7), 2);
    float shellR = 0.58 + 0.14 * lump;
    float shell = gauss(r - shellR, 0.16);
    float rim = gauss(r - shellR - 0.2, 0.13);
    float inside = 1.0 - smoothstep(shellR * 0.1, shellR, r);
    float edge = 1.0 - smoothstep(0.84, 0.99, r0);

    float hot = threads(u * 2.1, 5, 3.4 * fine, detail);
    float body = threads(u * 0.9 + float2(7.0, -3.0), 2, 1.8, detail);
    float patch = smoothstep(-0.12, 0.3, 0.56 * noise(p * 1.5 + float2(-4.0, 6.0)));
    float warm = threads(u * 2.7 + float2(17.0, -9.0), 4, 5.0 * fine, detail);
    float green = 0.7 * smoothstep(-0.05, 0.3, 0.56 * noise(p * 1.2 + float2(11.0, -3.0)));
    float dustCloud = smoothstep(-0.2, 0.35, fbm(u * 1.3 + float2(-4.0, 2.0), 3));
    float dustThreads = threads(u * 1.7 + float2(-11.0, 5.0), 4, 2.6 * fine, detail);

    float3 col = float3(0.0);
    float hotAmt = (hot * 1.75 + body * 0.3) * (shell + inside * 0.18);
    col += hotAmt * float3(0.30, 0.68, 1.0);
    float warmAmt = warm * 1.6 * patch * shell;
    col += warmAmt * float3(mix(1.0, 0.5, green), mix(0.72, 1.0, green), mix(0.14, 0.22, green));
    float dust = dustCloud * (0.4 + dustThreads * 1.5);
    float dustAmt = dust * (rim * 1.5 + shell * 0.6 + inside * 0.3);
    float pink = smoothstep(-0.15, 0.25, 0.56 * noise(p * 1.3 + float2(2.0, 2.0)));
    float orange = smoothstep(0.05, 0.35, 0.56 * noise(p * 1.1 + float2(-6.0, 1.0))) * (1.0 - pink);
    col += dustAmt * float3(1.0, mix(0.18, 0.08, pink) + 0.32 * orange, mix(0.10, 0.32, pink));

    float bowl = inside * smoothstep(0.1, 0.95, r / shellR);
    col += bowl * (0.06 * active + 0.5 * iLevel) * float3(0.32, 0.42, 1.0);

    float exposure = mix(0.55, 1.0, awake) * (1.0 + 0.2 * active + 0.55 * iLevel);
    col = 1.0 - exp(-col * (edge * exposure * 1.6));
    float lum = dot(col, float3(0.3, 0.55, 0.15));
    col = mix(float3(lum), col, mix(0.25, 1.0, awake));

    float2 cell = floor(p0 * 18.0);
    float2 h = hash22(cell + float2(41.0, 17.0));
    if (h.x > 0.955) {
        float2 s = float2(cell.x + 0.2 + 0.6 * h.y, cell.y + 0.2 + 0.6 * fract(h.x * 7.3)) / 18.0;
        float sd = length(p0 - s) * radiusPx;
        float bright = 0.25 + 0.75 * fract(h.y * 13.1);
        col += exp(-sd * sd * 0.8) * bright * smoothstep(30.0, 90.0, radiusPx) * (1.0 - clamp(col.r + col.g + col.b, 0.0, 1.0));
    }

    // Deep space behind the cloud fades out toward the edge, so the circle melts into whatever is behind it
    // (her own screens or another app) instead of ending in a black ring; a faint blue glow marks the rim.
    // All colours here are premultiplied: the cloud's light is drawn over the fading dark, the glow over both.
    float3 bg = float3(0.012, 0.020, 0.030);
    float teal = smoothstep(-0.1, 0.5, 0.56 * noise(p0 * 1.6 + float2(20.0, 0.0))) * smoothstep(0.35, 0.95, r0);
    bg += teal * float3(0.0, 0.040, 0.045);
    float bgA = 1.0 - smoothstep(0.42, 0.98, r0);
    float lightA = clamp(max(col.r, max(col.g, col.b)), 0.0, 1.0);
    float3 outC = col + bg * bgA * (1.0 - lightA);
    float outA = lightA + bgA * (1.0 - lightA);
    float haloK = (r0 - 0.9) / 0.09;
    float halo = 0.22 * exp(-haloK * haloK);
    outC = float3(0.30, 0.55, 1.0) * halo + outC * (1.0 - halo);
    outA = halo + outA * (1.0 - halo);
    float clip = 1.0 - smoothstep(0.96, 1.0, r0);
    return half4(half3(outC * clip), half(outA * clip));
}
"""

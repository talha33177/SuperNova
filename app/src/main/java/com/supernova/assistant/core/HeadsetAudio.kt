package com.supernova.assistant.core

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Opens the helmet's mic link (Bluetooth "call audio"), records from it and plays audio back.
 * Standard Bluetooth can only use a headset's mic through this call-audio link.
 */
class HeadsetAudio(private val context: Context) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var linkOpen = false

    class Recording(
        val samples: ShortArray,
        val sampleRate: Int,
        val source: String,
        val peakDb: Int,
        val averageDb: Int,
    )

    /** Headsets Android can currently play to, so the log shows the helmet's name. */
    fun connectedHeadsets(): List<String> =
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type in HEADSET_TYPES }
            .map { audioDeviceName(it) }
            .distinct()

    fun micLinkTargets(): List<String> =
        audioManager.availableCommunicationDevices.map { audioDeviceName(it) }

    /** The name of the Bluetooth headset that can give a mic link, if any ("R-01"). */
    fun micLinkDeviceName(): String? = micLinkDevice()?.productName?.toString()

    /** True when a connected Bluetooth headset offers a mic link. */
    fun hasMicLinkTarget(): Boolean = micLinkDevice() != null

    private fun micLinkDevice(): AudioDeviceInfo? = audioManager.availableCommunicationDevices.firstOrNull {
        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
    }

    suspend fun openMicLink(): Boolean {
        val device = micLinkDevice()
        // Already open (Nova was listening for "Hey Nova" through the headset): use it straight away.
        if (linkOpen && device != null && audioManager.communicationDevice?.id == device.id) return true
        if (device == null) {
            EventLog.add("MIC", "No connected Bluetooth headset offers a mic link")
            return false
        }
        // Android announces when the Bluetooth call audio is really connected; wait for that
        // instead of a fixed delay, so Nova can start talking as soon as possible.
        val connected = CompletableDeferred<Unit>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (isInitialStickyBroadcast) return
                if (intent.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1) == AudioManager.SCO_AUDIO_STATE_CONNECTED) {
                    connected.complete(Unit)
                }
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED), ContextCompat.RECEIVER_EXPORTED,
        )
        try {
            val started = SystemClock.elapsedRealtime()
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            if (!audioManager.setCommunicationDevice(device)) {
                EventLog.add("MIC", "Android refused to open the mic link to ${audioDeviceName(device)}")
                audioManager.mode = AudioManager.MODE_NORMAL
                return false
            }
            linkOpen = true
            val confirmed = withTimeoutOrNull(2_000) { connected.await() } != null
            delay(150) // let the audio settle
            val note = if (confirmed) "" else " (Android didn't confirm it)"
            EventLog.add(
                "MIC",
                "Mic link open after ${SystemClock.elapsedRealtime() - started} ms$note: " +
                    audioDeviceName(audioManager.communicationDevice),
            )
            return true
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    fun closeMicLink() {
        if (!linkOpen) return
        audioManager.clearCommunicationDevice()
        audioManager.mode = AudioManager.MODE_NORMAL
        linkOpen = false
    }

    @SuppressLint("MissingPermission") // Nova mode only starts once the mic permission is granted
    suspend fun record(seconds: Int, sampleRate: Int = 16_000): Recording? = withContext(Dispatchers.IO) {
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) return@withContext null
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer, sampleRate),
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return@withContext null
        }
        val samples = ShortArray(sampleRate * seconds)
        var count = 0
        recorder.startRecording()
        while (count < samples.size) {
            val read = recorder.read(samples, count, minOf(1024, samples.size - count))
            if (read <= 0) break
            count += read
        }
        val source = audioDeviceName(recorder.routedDevice)
        recorder.stop()
        recorder.release()

        var peak = 0
        var sumOfSquares = 0.0
        for (i in 0 until count) {
            val value = abs(samples[i].toInt())
            if (value > peak) peak = value
            sumOfSquares += value.toDouble() * value
        }
        val rms = if (count > 0) sqrt(sumOfSquares / count) else 0.0
        Recording(samples.copyOf(count), sampleRate, source, toDb(peak.toDouble()), toDb(rms))
    }

    suspend fun play(recording: Recording, throughMicLink: Boolean) = withContext(Dispatchers.IO) {
        if (recording.samples.isEmpty()) return@withContext
        val attributes = AudioAttributes.Builder()
            .setUsage(
                if (throughMicLink) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_MEDIA,
            )
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(recording.sampleRate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val track = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(recording.samples.size * 2)
            .build()
        track.write(recording.samples, 0, recording.samples.size)
        track.play()
        delay(recording.samples.size * 1000L / recording.sampleRate + 300)
        track.stop()
        track.release()
    }

    /** Saves a recording as a 16-bit mono WAV file, so it can be copied to the PC and checked. */
    suspend fun saveWav(recording: Recording, file: File) = withContext(Dispatchers.IO) {
        val dataBytes = recording.samples.size * 2
        val buffer = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
        buffer.put("fmt ".toByteArray()).putInt(16)
            .putShort(1.toShort()) // PCM
            .putShort(1.toShort()) // mono
            .putInt(recording.sampleRate)
            .putInt(recording.sampleRate * 2) // bytes per second
            .putShort(2.toShort()) // bytes per sample
            .putShort(16.toShort()) // bits per sample
        buffer.put("data".toByteArray()).putInt(dataBytes)
        for (sample in recording.samples) buffer.putShort(sample)
        file.writeBytes(buffer.array())
    }

    private fun toDb(value: Double): Int =
        if (value < 1.0) -96 else (20 * log10(value / 32768.0)).roundToInt()

    private companion object {
        val HEADSET_TYPES = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
        )
    }
}

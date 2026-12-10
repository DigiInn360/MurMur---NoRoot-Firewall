package app.murmur.core.pcap

import android.content.Context
import app.murmur.core.model.PacketSink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class CaptureFormat(val extension: String, val mime: String, val label: String) {
    PCAP("pcap", "application/vnd.tcpdump.pcap", "PCAP"),
    PCAPNG("pcapng", "application/x-pcapng", "PCAPNG"),
}

data class RecorderState(
    val recording: Boolean = false,
    val format: CaptureFormat = CaptureFormat.PCAP,
    val file: File? = null,
    val startedAt: Long? = null,
    val packets: Long = 0,
    /** Bytes written across every part of this recording. */
    val bytesWritten: Long = 0,
    val parts: Int = 0,
    /** Plain-language reason the last recording stopped on its own. */
    val error: String? = null,
)

/**
 * Writes every IP packet the engine hands over into a standard capture file Wireshark opens
 * directly: libpcap (LINKTYPE_RAW, microsecond timestamps) or PCAPNG.
 *
 * Files live in cacheDir/exports (shared through the FileProvider). A recording rotates into a
 * new part every [MAX_PART_BYTES] and keeps at most [MAX_PARTS] parts, so a forgotten
 * recording can never fill the phone. Thread-safe; the packet path takes one uncontended lock
 * and writes into a 256 KB buffer. Nothing is uploaded anywhere.
 */
class PcapRecorder(context: Context) : PacketSink {
    private val appContext = context.applicationContext

    private val _recording = MutableStateFlow(false)
    override val recording: StateFlow<Boolean> = _recording

    private val _state = MutableStateFlow(RecorderState())
    val state: StateFlow<RecorderState> = _state

    private val _recordings = MutableStateFlow<List<File>>(emptyList())
    /** Capture files on disk, newest first. */
    val recordings: StateFlow<List<File>> = _recordings

    @Volatile private var active = false
    private val lock = Any()
    private var out: BufferedOutputStream? = null
    private var format = CaptureFormat.PCAP
    private var baseName = ""
    private var partFile: File? = null
    private var partBytes = 0L
    private var totalBytes = 0L
    private var packets = 0L
    private var parts = 0
    private var startedAt = 0L
    private var lastPublish = 0L
    private var lastFlush = 0L
    private val sessionParts = ArrayDeque<File>()
    private val header = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
    private val pad = ByteArray(4)

    init { refreshRecordings() }

    fun exportDir(): File = File(appContext.cacheDir, "exports").apply { mkdirs() }

    fun setFormat(f: CaptureFormat) {
        synchronized(lock) {
            if (active) return
            format = f
            _state.value = _state.value.copy(format = f)
        }
    }

    /** Starts a new recording. Returns false (with [RecorderState.error]) if the file can't be created. */
    fun start(): Boolean = synchronized(lock) {
        if (active) return true
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        baseName = "murmur-$stamp"
        totalBytes = 0; packets = 0; parts = 0
        startedAt = System.currentTimeMillis()
        sessionParts.clear()
        try {
            openPart()
        } catch (_: IOException) {
            closeQuietly()
            _state.value = RecorderState(format = format, error = "Could not create the capture file")
            return false
        }
        active = true
        _recording.value = true
        publish(force = true)
        refreshRecordings()
        true
    }

    fun stop() {
        synchronized(lock) {
            if (!active) return
            active = false
            closeQuietly()
            _recording.value = false
            _state.value = _state.value.copy(recording = false)
        }
        refreshRecordings()
    }

    override fun onPacket(packet: ByteArray, offset: Int, length: Int, timestampMicros: Long) {
        if (!active) return
        synchronized(lock) {
            if (!active) return
            val o = out ?: return
            val cap = minOf(length, SNAPLEN)
            try {
                if (partBytes + cap + 32 > MAX_PART_BYTES) {
                    rotate()
                }
                val w = writeRecord(out ?: o, packet, offset, cap, length, timestampMicros)
                partBytes += w; totalBytes += w; packets++
                val now = System.currentTimeMillis()
                if (now - lastFlush > FLUSH_EVERY_MS) { out?.flush(); lastFlush = now }
                if (now - lastPublish > PUBLISH_EVERY_MS) publish(force = false)
            } catch (_: IOException) {
                active = false
                closeQuietly()
                _recording.value = false
                _state.value = _state.value.copy(recording = false, error = "Recording stopped: the phone could not write the file (storage full?)")
            }
        }
    }

    fun delete(file: File) {
        synchronized(lock) { if (active && file == partFile) return }
        if (file.parentFile == exportDir()) file.delete()
        refreshRecordings()
    }

    fun refreshRecordings() {
        _recordings.value = exportDir()
            .listFiles { f -> f.isFile && (f.name.endsWith(".pcap") || f.name.endsWith(".pcapng")) }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
    }

    // ---- writing (all under lock) ----

    private fun openPart() {
        parts++
        val suffix = if (parts == 1) "" else "-part%02d".format(Locale.US, parts)
        val f = File(exportDir(), "$baseName$suffix.${format.extension}")
        val stream = BufferedOutputStream(FileOutputStream(f), 256 * 1024)
        out = stream
        partFile = f
        partBytes = writeFileHeader(stream).toLong()
        totalBytes += partBytes
        sessionParts.addLast(f)
        while (sessionParts.size > MAX_PARTS) sessionParts.removeFirst().delete()
    }

    private fun rotate() {
        out?.flush(); out?.close(); out = null
        openPart()
        publish(force = true)
        refreshRecordings()
    }

    private fun closeQuietly() {
        try { out?.flush(); out?.close() } catch (_: IOException) {}
        out = null
    }

    private fun publish(force: Boolean) {
        lastPublish = System.currentTimeMillis()
        _state.value = RecorderState(
            recording = active,
            format = format,
            file = partFile,
            startedAt = startedAt,
            packets = packets,
            bytesWritten = totalBytes,
            parts = parts,
        )
    }

    private fun writeFileHeader(o: BufferedOutputStream): Int = when (format) {
        CaptureFormat.PCAP -> {
            header.clear()
            header.putInt(0xA1B2C3D4.toInt()) // magic, microsecond timestamps
            header.putShort(2).putShort(4)     // version 2.4
            header.putInt(0)                   // thiszone
            header.putInt(0)                   // sigfigs
            header.putInt(SNAPLEN)
            header.putInt(LINKTYPE_RAW)
            o.write(header.array(), 0, header.position())
            24
        }
        CaptureFormat.PCAPNG -> {
            // Section Header Block with shb_userappl = "Murmur"
            val app = "Murmur".toByteArray()
            val appPadded = (app.size + 3) and 3.inv()
            val shbLen = 28 + 4 + appPadded + 4
            header.clear()
            header.putInt(0x0A0D0D0A).putInt(shbLen).putInt(0x1A2B3C4D)
            header.putShort(1).putShort(0).putLong(-1L)
            header.putShort(4).putShort(app.size.toShort())
            o.write(header.array(), 0, header.position())
            o.write(app); o.write(pad, 0, appPadded - app.size)
            header.clear()
            header.putShort(0).putShort(0).putInt(shbLen) // opt_endofopt, trailing length
            // Interface Description Block: raw IP, default microsecond resolution
            header.putInt(1).putInt(20).putShort(LINKTYPE_RAW.toShort()).putShort(0).putInt(SNAPLEN).putInt(20)
            o.write(header.array(), 0, header.position())
            shbLen + 20
        }
    }

    private fun writeRecord(o: BufferedOutputStream, data: ByteArray, off: Int, cap: Int, orig: Int, tsMicros: Long): Int {
        header.clear()
        return when (format) {
            CaptureFormat.PCAP -> {
                header.putInt((tsMicros / 1_000_000).toInt())
                header.putInt((tsMicros % 1_000_000).toInt())
                header.putInt(cap).putInt(orig)
                o.write(header.array(), 0, 16)
                o.write(data, off, cap)
                16 + cap
            }
            CaptureFormat.PCAPNG -> {
                val padded = (cap + 3) and 3.inv()
                val total = 32 + padded
                header.putInt(6).putInt(total).putInt(0)
                header.putInt((tsMicros ushr 32).toInt()).putInt(tsMicros.toInt())
                header.putInt(cap).putInt(orig)
                o.write(header.array(), 0, 28)
                o.write(data, off, cap)
                if (padded > cap) o.write(pad, 0, padded - cap)
                header.clear(); header.putInt(total)
                o.write(header.array(), 0, 4)
                total
            }
        }
    }

    companion object {
        const val LINKTYPE_RAW = 101
        const val SNAPLEN = 65535
        const val MAX_PART_BYTES = 64L shl 20
        const val MAX_PARTS = 4
        private const val FLUSH_EVERY_MS = 2_000L
        private const val PUBLISH_EVERY_MS = 500L
    }
}

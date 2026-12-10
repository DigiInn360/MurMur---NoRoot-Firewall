package app.murmur.core.pcap

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import app.murmur.core.model.Connection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.OutputStream
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class TableFormat(val extension: String, val mime: String) {
    CSV("csv", "text/csv"),
    JSON("json", "application/json"),
}

/**
 * Exports of on-device data. Files are written to cacheDir/exports and leave the phone only
 * when the user picks a destination in the share sheet or the system file picker.
 */
object ExportFiles {
    private fun authority(ctx: Context) = "${ctx.packageName}.files"

    fun exportDir(ctx: Context): File = File(ctx.cacheDir, "exports").apply { mkdirs() }

    fun mimeFor(file: File): String = when (file.extension) {
        "pcap" -> CaptureFormat.PCAP.mime
        "pcapng" -> CaptureFormat.PCAPNG.mime
        "csv" -> TableFormat.CSV.mime
        "json" -> TableFormat.JSON.mime
        else -> "application/octet-stream"
    }

    /** A chooser intent that grants the receiving app read access to [file] only. */
    fun shareIntent(ctx: Context, file: File, title: String): Intent {
        val uri = FileProvider.getUriForFile(ctx, authority(ctx), file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeFor(file)
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Copies [file] to a document the user created with ACTION_CREATE_DOCUMENT. */
    suspend fun copyTo(ctx: Context, file: File, target: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            ctx.contentResolver.openOutputStream(target, "w")?.use { out -> file.inputStream().use { it.copyTo(out) } } != null
        } catch (_: Exception) { false }
    }

    /** Writes the connection table straight into a user-created document. */
    suspend fun writeTableTo(ctx: Context, rows: List<Connection>, format: TableFormat, target: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            ctx.contentResolver.openOutputStream(target, "w")?.use { writeTable(rows, format, it) } != null
        } catch (_: Exception) { false }
    }

    /** Writes the connection table to cacheDir/exports and returns the file for sharing. */
    suspend fun writeTableFile(ctx: Context, rows: List<Connection>, format: TableFormat): File = withContext(Dispatchers.IO) {
        val f = File(exportDir(ctx), "${suggestedTableName()}.${format.extension}")
        f.outputStream().use { writeTable(rows, format, it) }
        f
    }

    fun suggestedTableName(): String =
        "murmur-connections-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    fun writeTable(rows: List<Connection>, format: TableFormat, out: OutputStream) {
        val w = out.bufferedWriter()
        when (format) {
            TableFormat.CSV -> writeCsv(rows, w)
            TableFormat.JSON -> writeJson(rows, w)
        }
        w.flush()
    }

    private val COLUMNS = listOf(
        "id", "first_seen", "last_seen", "app", "package", "uid", "protocol", "app_protocol",
        "src_ip", "src_port", "dst_ip", "dst_port", "domain", "country",
        "bytes_sent", "bytes_recv", "packets_sent", "packets_recv",
        "status", "block_reason", "threat_list", "threat_indicator",
    )

    private fun iso(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    private fun writeCsv(rows: List<Connection>, w: Writer) {
        w.write(COLUMNS.joinToString(","))
        w.write("\r\n")
        for (c in rows) {
            val cells = listOf(
                c.id.toString(), iso(c.firstSeen), iso(c.lastSeen), text(c.appLabel), text(c.packageName), c.uid.toString(),
                c.proto.name, text(c.l7), c.srcIp, c.srcPort.toString(), c.dstIp, c.dstPort.toString(), text(c.domain),
                text(c.countryCode), c.bytesSent.toString(), c.bytesRecv.toString(), c.pktsSent.toString(), c.pktsRecv.toString(),
                c.status.name, c.blockReason?.name.orEmpty(), text(c.threat?.listName), text(c.threat?.indicator),
            )
            w.write(cells.joinToString(",") { csvEscape(it) })
            w.write("\r\n")
        }
    }

    /** Neutralises spreadsheet formula injection in free-text cells (app labels come from other apps). */
    private fun text(s: String?): String {
        if (s.isNullOrEmpty()) return ""
        return if (s[0] in "=+-@\t\r") "'$s" else s
    }

    private fun csvEscape(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    private fun writeJson(rows: List<Connection>, w: Writer) {
        val arr = JsonArray(rows.map { c ->
            buildJsonObject {
                put("id", c.id)
                put("first_seen", iso(c.firstSeen))
                put("last_seen", iso(c.lastSeen))
                put("app", c.appLabel)
                put("package", c.packageName)
                put("uid", c.uid)
                put("protocol", c.proto.name)
                put("app_protocol", c.l7)
                put("src_ip", c.srcIp); put("src_port", c.srcPort)
                put("dst_ip", c.dstIp); put("dst_port", c.dstPort)
                put("domain", c.domain)
                put("country", c.countryCode)
                put("bytes_sent", c.bytesSent); put("bytes_recv", c.bytesRecv)
                put("packets_sent", c.pktsSent); put("packets_recv", c.pktsRecv)
                put("status", c.status.name)
                put("block_reason", c.blockReason?.name)
                put("threat", c.threat?.let { t ->
                    buildJsonObject { put("list", t.listName); put("indicator", t.indicator); put("kind", t.kind.name) }
                } ?: JsonNull)
            }
        })
        w.write(Json { prettyPrint = true }.encodeToString(JsonArray.serializer(), arr))
    }
}

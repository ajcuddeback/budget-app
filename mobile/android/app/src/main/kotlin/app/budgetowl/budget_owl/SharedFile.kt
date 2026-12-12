package app.budgetowl.budget_owl

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * A statement file another app (the bank's) shares to Budget Owl: ACTION_SEND with EXTRA_STREAM,
 * or ACTION_VIEW (issue #119). Dart's lib/core/platform/shared_file.dart is the other end.
 *
 * Every guard is here, on the native side, before Dart sees a byte:
 *  - only `content://` URIs; never `file://` (another app could name one of our private files);
 *  - never a URI whose authority is our own package's or one of our own providers (a FileProvider
 *    here would serve our cache, which another app could aim at), so a crafted share cannot make
 *    this app read its own files and offer them for upload;
 *  - only the statement MIME types the manifest declares (an explicit intent can skip the filter);
 *  - read through the ContentResolver as a stream, stopping at MAX_BYTES + 1: over the cap is a
 *    "tooLarge" answer, never a truncated file;
 *  - the display name comes from OpenableColumns, cleaned to a short base name;
 *  - the bytes are returned to Dart in memory and never written to app storage;
 *  - an expected failure is a typed answer, never an exception.
 */
internal object SharedFile {
    /** The most Budget Owl imports (docs/features/file-import.md, decision 1): 5 MiB. */
    const val MAX_BYTES = 5L * 1024 * 1024

    private const val MAX_NAME = 100
    private const val FALLBACK_NAME = "statement"

    /** What the AndroidManifest's intent filters declare, lower case, and nothing else. */
    private val TYPES =
        setOf(
            "text/csv",
            "text/comma-separated-values",
            "text/x-csv",
            "application/csv",
            "application/x-csv",
            "application/ofx",
            "application/x-ofx",
            "application/vnd.intu.qfx",
            "application/x-qfx",
            "application/qif",
            "application/x-qif",
            "text/x-qif",
        )

    /** What was shared, kept until Dart takes it: the address, not the bytes. */
    class Pending(val uri: Uri?, val type: String?)

    /** The share an intent carries, or null if it is not one (a launcher start, say). */
    fun pendingFrom(intent: Intent?): Pending? {
        intent ?: return null
        val uri: Uri? =
            when (intent.action) {
                Intent.ACTION_SEND ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    } else {
                        @Suppress("DEPRECATION") intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                    }
                Intent.ACTION_VIEW -> intent.data
                else -> return null
            }
        return Pending(uri, intent.type)
    }

    /**
     * The answer Dart gets: `{name, bytes}`, or `{error}` with `tooLarge`, `unreadable` or
     * `unsupported`. Blocking I/O: call off the main thread.
     */
    fun read(context: Context, pending: Pending): Map<String, Any?> {
        val uri = pending.uri ?: return failure("unsupported")
        if (!allowed(context, uri)) return failure("unsupported")
        val resolver = context.contentResolver
        return try {
            val type = (pending.type ?: resolver.getType(uri))?.substringBefore(';')?.trim()
            if (type == null || type.lowercase(Locale.ROOT) !in TYPES) return failure("unsupported")
            val bytes = readCapped(resolver, uri) ?: return failure("tooLarge")
            mapOf("name" to displayName(resolver, uri), "bytes" to bytes)
        } catch (e: Exception) {
            // SecurityException (no grant), FileNotFoundException, a provider that died, ...
            failure("unreadable")
        }
    }

    private fun failure(code: String): Map<String, Any?> = mapOf("error" to code)

    /** `content://` only, and not ours: see the class comment. */
    private fun allowed(context: Context, uri: Uri): Boolean {
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.scheme, ignoreCase = true)) return false
        val authority = uri.authority?.lowercase(Locale.ROOT) ?: return false
        val own = context.packageName.lowercase(Locale.ROOT)
        // Our package name, or anything prefixed by it ("<package>.fileprovider", the share
        // plugin's provider): those serve this app's private files.
        return authority != own && !authority.startsWith("$own.")
    }

    /** Null when the file is larger than [MAX_BYTES]: it reads one byte past the cap, and stops. */
    private fun readCapped(resolver: ContentResolver, uri: Uri): ByteArray? {
        val input = resolver.openInputStream(uri) ?: throw java.io.IOException("no stream")
        return input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0L
            while (true) {
                val room = minOf(buffer.size.toLong(), MAX_BYTES + 1 - total).toInt()
                val n = stream.read(buffer, 0, room)
                if (n < 0) break
                total += n
                if (total > MAX_BYTES) return@use null
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
    }

    /** OpenableColumns.DISPLAY_NAME, cleaned. Only its extension is used, and it is never sent. */
    private fun displayName(resolver: ContentResolver, uri: Uri): String {
        val raw =
            try {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            } catch (e: Exception) {
                null
            }
        return cleanName(raw)
    }

    /**
     * A base name only: whatever follows the last `/` or `\`, with control, format (bidi
     * override) and path-ish characters removed, at most [MAX_NAME] characters, and never empty.
     */
    fun cleanName(raw: String?): String {
        val base = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\')
        val kept = StringBuilder()
        var index = 0
        while (index < base.length && kept.length < MAX_NAME) {
            val point = base.codePointAt(index)
            index += Character.charCount(point)
            val type = Character.getType(point)
            val bad =
                type == Character.CONTROL.toInt() ||
                    type == Character.FORMAT.toInt() ||
                    type == Character.SURROGATE.toInt() ||
                    type == Character.UNASSIGNED.toInt() ||
                    point < 0x20 ||
                    point == 0x7f ||
                    (point < 0x80 && "/\\:*?\"<>|".indexOf(point.toChar()) >= 0)
            if (!bad) kept.appendCodePoint(point)
        }
        val name = kept.toString().trim().trimStart('.')
        return if (name.isEmpty()) FALLBACK_NAME else name
    }
}

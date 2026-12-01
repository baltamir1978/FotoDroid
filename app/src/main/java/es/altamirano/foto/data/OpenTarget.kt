package es.altamirano.foto.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File

/**
 * Lo que otra app pide abrir («Abrir con…» desde Archivos, las descargas, un adjunto): la foto o el
 * vídeo y, si se sabe en qué carpeta está y se puede, el resto de esa carpeta para pasar de uno a
 * otro como en la galería.
 */
object OpenTarget {

    /** Lo que se enseña: la lista y en cuál se empieza. */
    data class Opened(val items: List<MediaItem>, val index: Int)

    /**
     * [withFolder]: con la carpeta entera (si la app va con bloqueo, sólo el archivo pedido: la otra app
     * te deja ver ése, no lo demás).
     */
    fun open(ctx: Context, uri: Uri, mimeHint: String?, withFolder: (folder: String) -> Boolean): Opened? {
        val file = runCatching { pathOf(ctx, uri) }.getOrNull()?.let(::File)?.takeIf { it.isFile && it.canRead() }
        if (file != null) {
            val folder = file.parent
            val all = if (folder != null && withFolder(folder)) siblings(File(folder)) else emptyList()
            val list = all.takeIf { l -> l.any { it.path == file.path } } ?: listOfNotNull(fromFile(file))
            val i = list.indexOfFirst { it.path == file.path }
            if (i >= 0) return Opened(list, i)
        }
        // Sin ruta (un adjunto, una app con su propio proveedor): sólo lo pedido, por su URI.
        val mime = mimeHint?.takeIf { it.startsWith("image/") || it.startsWith("video/") } ?: ctx.contentResolver.getType(uri) ?: return null
        if (!mime.startsWith("image/") && !mime.startsWith("video/")) return null
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Archivo"
        var size = 0L
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { name = it }
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        val now = System.currentTimeMillis()
        return Opened(listOf(MediaItem(
            id = FileScanner.idFor(uri.toString()), path = "", name = name, folder = "", isVideo = mime.startsWith("video/"),
            mime = mime, size = size, date = now, modified = now, durationMs = 0, width = 0, height = 0, external = uri,
        )), 0)
    }

    /** Las fotos y vídeos de [dir], de lo más nuevo a lo más viejo (como la galería de serie). */
    fun siblings(dir: File): List<MediaItem> =
        dir.listFiles().orEmpty().mapNotNull { fromFile(it) }.sortedWith(compareBy<MediaItem>({ it.date }, { it.name }).reversed())

    private fun fromFile(f: File): MediaItem? {
        if (!f.isFile || f.name.startsWith(".")) return null
        val kind = kindOf(f.name) ?: return null
        val len = f.length().takeIf { it > 0 } ?: return null
        val mod = f.lastModified()
        return MediaItem(
            id = FileScanner.idFor(f.path), path = f.path, name = f.name, folder = f.parent.orEmpty(), isVideo = kind.second,
            mime = kind.first, size = len, date = mod, modified = mod, durationMs = 0, width = 0, height = 0,
        )
    }

    /** (tipo MIME, es vídeo) por la extensión, o null si no es foto ni vídeo. */
    fun kindOf(name: String): Pair<String, Boolean>? {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            in FileScanner.VIDEO -> FileScanner.mimeOf(ext, video = true) to true
            in FileScanner.IMAGE -> FileScanner.mimeOf(ext, video = false) to false
            else -> null
        }
    }

    /** La ruta del archivo detrás de [uri], si se puede saber. */
    private fun pathOf(ctx: Context, uri: Uri): String? {
        if (uri.scheme == "file") return uri.path
        if (uri.scheme != "content") return null
        if (DocumentsContract.isDocumentUri(ctx, uri)) {
            val id = DocumentsContract.getDocumentId(uri)
            when (uri.authority) {
                "com.android.externalstorage.documents" -> return storagePath(id)
                "com.android.providers.downloads.documents" -> {
                    if (id.startsWith("raw:")) return id.removePrefix("raw:")
                    val n = id.substringAfter("msf:").toLongOrNull() ?: id.toLongOrNull() ?: return null
                    return dataOf(ctx, ContentUris.withAppendedId(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), n))
                }
                "com.android.providers.media.documents" -> {
                    val n = id.substringAfter(':').toLongOrNull() ?: return null
                    return dataOf(ctx, ContentUris.withAppendedId(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), n))
                }
            }
        }
        // MediaStore y los proveedores que todavía dan `_data`.
        return dataOf(ctx, uri)
    }

    @Suppress("DEPRECATION")   // `DATA` sigue funcionando con «acceso a todos los archivos».
    private fun dataOf(ctx: Context, uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.startsWith("/") }

    /**
     * El id de un documento de «Archivos» a ruta: `primary:DCIM/a.jpg` → `/storage/emulated/0/DCIM/a.jpg`;
     * una tarjeta, `1A2B-3C4D:Fotos/a.jpg` → `/storage/1A2B-3C4D/Fotos/a.jpg`.
     */
    fun storagePath(docId: String): String? {
        val volume = docId.substringBefore(':', "").takeIf { it.isNotEmpty() } ?: return null
        val rest = docId.substringAfter(':')
        val root = if (volume.equals("primary", ignoreCase = true)) "/storage/emulated/0" else "/storage/$volume"
        return if (rest.isEmpty()) root else "$root/$rest"
    }
}

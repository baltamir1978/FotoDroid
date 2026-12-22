package es.altamirano.foto

import android.os.Environment
import android.os.SystemClock
import es.altamirano.common.jarvis.JarvisLink
import es.altamirano.foto.data.Category
import es.altamirano.foto.data.ConfigStore
import es.altamirano.foto.data.Entry
import es.altamirano.foto.data.FileScanner
import es.altamirano.foto.data.MediaItem
import es.altamirano.foto.data.MediaRepository
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Lo que Jarvis (el asistente) puede pedirle a la galería: qué carpetas hay, qué fotos y vídeos tiene una
 * carpeta o unas fechas, y **pasarlas al ordenador** («pasa las fotos de hoy a la carpeta tal»): la orden
 * `enviar` devuelve la lista en `subir` y Jarvis lee cada archivo por esta misma puerta y lo sube a su
 * servidor. Ver `JarvisLink` en droid-common: sólo contesta a la app de Jarvis, comprobando su firma.
 *
 * Las carpetas ocultas y las ignoradas no existen para Jarvis: ni se listan ni se dejan leer.
 */
class JarvisDoor : JarvisLink() {
    override val app = "FotoDroid"
    override val about = "La galería de fotos y vídeos del móvil de Bruno, por carpetas. Sirve para saber qué fotos hay y para pasarlas al ordenador."

    private val filters = mapOf(
        "carpeta" to "nombre de la carpeta (opcional; p. ej. Camera, Screenshots, WhatsApp Images)",
        "desde" to "AAAA-MM-DD (opcional; «hoy» = la fecha de hoy)", "hasta" to "AAAA-MM-DD, incluido (opcional)",
        "tipo" to "foto | video | todo (por defecto todo)", "cuantas" to "sólo las N más recientes (opcional)",
    )

    override val orders = listOf(
        Order("carpetas", "Las carpetas con fotos o vídeos: cuántos tiene cada una y de cuándo es el último."),
        Order("fotos", "Las fotos y vídeos que casan con el filtro, las más recientes primero (nombre, carpeta, fecha y tamaño). No las manda.", filters),
        Order(
            "enviar", "Pasa al ordenador las fotos y vídeos que casan con el filtro (máx. $MAX_FILES archivos y $MAX_MB MB por orden; si hay más, lo dice y se repite con «saltar»). Devuelve dónde ha quedado cada uno en el ordenador para moverlos a la carpeta que Bruno diga. Pon al menos un filtro.",
            filters + mapOf("saltar" to "cuántas de las más recientes saltarse (para seguir con una tanda anterior)"),
        ),
    )

    override fun run(order: String, args: JSONObject): JSONObject = when (order) {
        "carpetas" -> JSONObject().put("carpetas", JSONArray(items().groupBy { it.folder }.map { (folder, list) ->
            JSONObject().put("carpeta", File(folder).name).put("ruta", shortPath(folder)).put("archivos", list.size)
                .put("videos", list.count { it.isVideo }).put("ultimo", day(list.maxOf { it.date }))
        }.sortedByDescending { it.getInt("archivos") }))
        "fotos" -> {
            val all = pick(args)
            JSONObject().put("total", all.size).put("mb", mb(all.sumOf { it.size }))
                .put("archivos", JSONArray(all.take(60).map { describe(it) }))
        }
        "enviar" -> {
            if (listOf("carpeta", "desde", "hasta", "cuantas").none { args.has(it) }) JSONObject().put("error", "di qué fotos: una carpeta, unas fechas o cuántas")
            else {
                val all = pick(args).drop(args.optInt("saltar", 0).coerceAtLeast(0))
                var bytes = 0L
                val batch = all.take(MAX_FILES).takeWhile { item -> (bytes + item.size <= MAX_MB * 1024L * 1024L || bytes == 0L).also { ok -> if (ok) bytes += item.size } }
                JSONObject().put("total_que_casan", all.size).put("en_esta_tanda", batch.size).put("mb", mb(bytes))
                    .put("subir", JSONArray(batch.map { JSONObject().put("id", it.id.toString()).put("nombre", it.name) }))
                    .apply { if (batch.size < all.size) put("quedan", all.size - batch.size).put("para_seguir", "repite con saltar = ${args.optInt("saltar", 0) + batch.size}") }
            }
        }
        else -> JSONObject().put("error", "no sé qué es «$order»")
    }

    /** Sólo lo que no está oculto ni ignorado (ver [items]). */
    override fun file(id: String): File? = items().firstOrNull { it.id.toString() == id }?.let { File(it.path) }

    private fun pick(args: JSONObject): List<MediaItem> {
        val zone = ZoneId.systemDefault()
        fun dayOf(key: String) = args.optString(key).trim().lowercase().let { v ->
            when (v) { "" -> null; "hoy" -> LocalDate.now(zone); "ayer" -> LocalDate.now(zone).minusDays(1); else -> runCatching { LocalDate.parse(v) }.getOrNull() }
        }
        val from = dayOf("desde")?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
        val to = dayOf("hasta")?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
        val folder = plain(args.optString("carpeta"))
        val type = plain(args.optString("tipo"))
        val all = items().filter { item ->
            (folder.isEmpty() || plain(File(item.folder).name) == folder || plain(item.folder).contains(folder)) &&
                (from == null || item.date >= from) && (to == null || item.date < to) &&
                when { type.startsWith("foto") -> !item.isVideo; type.startsWith("video") -> item.isVideo; else -> true }
        }.sortedByDescending { it.date }
        return if (args.has("cuantas")) all.take(args.optInt("cuantas").coerceAtLeast(1)) else all
    }

    /** Lo que indexa el sistema y lo que encuentra el recorrido de archivos, sin las carpetas ocultas o ignoradas (sueltas o en un grupo). Un escaneo vale un rato. */
    private fun items(): List<MediaItem> {
        cached?.takeIf { SystemClock.elapsedRealtime() - cachedAt < 120_000L }?.let { return it }
        val context = context!!
        val config = ConfigStore(context.filesDir).load()
        val groupOf = HashMap<String, String>()
        config.groups.forEach { (id, g) -> g.folders.forEach { groupOf[it] = Entry.GROUP_PREFIX + id } }
        val store = MediaRepository(context).scan()
        // Como la galería: además de lo indexado, lo que sólo se ve recorriendo los archivos (carpetas con
        // `.nomedia`, las de Documentos…). Sin esto Jarvis veía 1 carpeta de las 7 de Bruno (22-dic-2026).
        val extra = if (!config.settings.scanFiles) emptyList() else runCatching {
            val known = store.mapTo(HashSet(store.size * 2)) { it.path }
            val skip = config.categories.filter { it.value == Category.IGNORED && !it.key.startsWith(Entry.GROUP_PREFIX) }.keys
            FileScanner(context).scan(known, skip, config.settings.dotFolders).filter { it.path !in known }
        }.getOrDefault(emptyList())
        return (store + extra).filter { config.categoryOf(groupOf[it.folder] ?: it.folder) == Category.NORMAL }
            .also { cached = it; cachedAt = SystemClock.elapsedRealtime() }
    }

    private fun describe(i: MediaItem) = JSONObject().put("nombre", i.name).put("carpeta", File(i.folder).name).put("fecha", day(i.date))
        .put("mb", mb(i.size)).apply { if (i.isVideo) put("video", true) }

    private fun shortPath(path: String) = path.removePrefix(Environment.getExternalStorageDirectory().path).trimStart('/')
    private fun mb(bytes: Long) = Math.round(bytes / 1024.0 / 1024.0 * 10) / 10.0
    private fun day(ms: Long) = DAY.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
    private fun plain(s: String) = Normalizer.normalize(s.lowercase().trim(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    private companion object {
        const val MAX_FILES = 40
        const val MAX_MB = 250
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        @Volatile var cached: List<MediaItem>? = null
        @Volatile var cachedAt = 0L
    }
}

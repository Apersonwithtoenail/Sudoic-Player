/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.menu.equalizer

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.audiodsp.TenBandEqAudioProcessor
import moe.rukamori.archivetune.playback.EqProfile
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal data class AutoEqCatalogEntry(
    val id: String,
    val name: String,
    val source: String,
    val formFactor: String,
    val preampMb: Int? = null,
    val bandLevelsMb: List<Int>? = null,
    val relativePath: String? = null,
) {
    val isBuiltIn: Boolean get() = bandLevelsMb != null
}

internal object AutoEqRepository {
    private const val AUTOEQ_RAW_BASE =
        "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results"
    private const val INDEX_CACHE_FILE = "autoeq_index_v1.md"
    private const val INDEX_CACHE_MAX_AGE_MS = 7L * 24L * 60L * 60L * 1000L

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient
            .Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    @Volatile
    private var cachedOnlineIndex: List<AutoEqCatalogEntry>? = null
    private val resolvedProfileCache = ConcurrentHashMap<String, EqProfile>()

    /**
     * Curated offline catalog of popular headphones & IEMs with 10-band ISO AutoEq curves
     * (31, 62, 125, 250, 500, 1k, 2k, 4k, 8k, 16k Hz in millibels) so AutoEq works instantly
     * even offline.
     */
    val builtInCatalog: List<AutoEqCatalogEntry> =
        listOf(
            builtIn("sony-wh1000xm5", "Sony WH-1000XM5", "oratory1990", "Over-ear", -420, listOf(220, -180, -340, -280, -60, 140, 260, 410, 180, -120)),
            builtIn("sony-wh1000xm4", "Sony WH-1000XM4", "oratory1990", "Over-ear", -490, listOf(110, -220, -450, -360, -80, 180, 320, 480, 240, -160)),
            builtIn("sony-wh1000xm3", "Sony WH-1000XM3", "oratory1990", "Over-ear", -520, listOf(90, -260, -480, -390, -100, 160, 340, 510, 260, -180)),
            builtIn("sony-wf1000xm5", "Sony WF-1000XM5", "crinacle", "In-ear", -360, listOf(120, -80, -160, -140, 40, 120, 240, 350, 210, -90)),
            builtIn("sony-wf1000xm4", "Sony WF-1000XM4", "crinacle", "In-ear", -440, listOf(160, -40, -190, -220, -40, 140, 290, 430, 310, 80)),
            builtIn("sony-mdr7506", "Sony MDR-7506", "oratory1990", "Over-ear", -540, listOf(520, 340, 120, -60, -80, -120, -240, -380, -160, 120)),
            builtIn("apple-airpods-pro-2", "Apple AirPods Pro 2", "crinacle", "In-ear", -260, listOf(80, 40, -60, -90, 20, 80, 160, 250, 140, -60)),
            builtIn("apple-airpods-max", "Apple AirPods Max", "oratory1990", "Over-ear", -410, listOf(160, 80, -90, -140, 40, 120, 260, 390, 180, 90)),
            builtIn("apple-airpods-3", "Apple AirPods (3rd gen)", "Rtings", "Earbud", -580, listOf(560, 420, 180, -80, -160, -60, 120, 240, 180, 120)),
            builtIn("sennheiser-hd600", "Sennheiser HD 600", "oratory1990", "Over-ear", -560, listOf(550, 380, 140, -60, -40, -80, -120, -180, 60, 140)),
            builtIn("sennheiser-hd650", "Sennheiser HD 650", "oratory1990", "Over-ear", -580, listOf(570, 390, 110, -120, -80, -40, 40, 140, 180, 220)),
            builtIn("sennheiser-hd660s", "Sennheiser HD 660S", "oratory1990", "Over-ear", -540, listOf(520, 360, 120, -80, -60, -40, 80, 210, 240, 180)),
            builtIn("sennheiser-hd560s", "Sennheiser HD 560S", "oratory1990", "Over-ear", -420, listOf(410, 240, 80, -40, -20, -40, -110, -180, 40, 80)),
            builtIn("sennheiser-momentum-4", "Sennheiser Momentum 4 Wireless", "oratory1990", "Over-ear", -360, listOf(-120, -260, -240, -120, 60, 140, 240, 340, 120, -80)),
            builtIn("sennheiser-ie200", "Sennheiser IE 200", "crinacle", "In-ear", -310, listOf(220, 120, -40, -80, 40, 80, 180, 290, -120, 60)),
            builtIn("ath-m50x", "Audio-Technica ATH-M50x", "oratory1990", "Over-ear", -380, listOf(140, -120, -220, -140, 120, 160, 220, 360, -140, -180)),
            builtIn("ath-m40x", "Audio-Technica ATH-M40x", "oratory1990", "Over-ear", -340, listOf(210, 40, -140, -120, 80, 120, 180, 310, -180, -120)),
            builtIn("beyer-dt770-80", "Beyerdynamic DT 770 Pro (80 Ohm)", "oratory1990", "Over-ear", -460, listOf(240, 80, -120, -180, 140, 160, 260, 380, -440, -160)),
            builtIn("beyer-dt880", "Beyerdynamic DT 880 Pro", "oratory1990", "Over-ear", -540, listOf(520, 340, 120, -60, 20, 40, 120, 180, -380, -140)),
            builtIn("beyer-dt990", "Beyerdynamic DT 990 Pro", "oratory1990", "Over-ear", -480, listOf(460, 180, -160, -220, 80, 120, 210, 280, -520, -240)),
            builtIn("bose-qc45", "Bose QuietComfort 45", "oratory1990", "Over-ear", -390, listOf(180, 40, -120, -140, 60, 120, 240, 370, -220, -140)),
            builtIn("bose-qc-ultra", "Bose QuietComfort Ultra", "Rtings", "Over-ear", -340, listOf(80, -140, -240, -160, 40, 120, 220, 320, 140, -80)),
            builtIn("bose-qc35ii", "Bose QuietComfort 35 II", "oratory1990", "Over-ear", -360, listOf(140, -40, -160, -140, 40, 100, 210, 340, 160, -120)),
            builtIn("samsung-buds2-pro", "Samsung Galaxy Buds2 Pro", "crinacle", "In-ear", -240, listOf(80, 20, -60, -80, 20, 60, 120, 180, -180, -60)),
            builtIn("samsung-buds-pro", "Samsung Galaxy Buds Pro", "crinacle", "In-ear", -290, listOf(60, -60, -140, -120, 40, 80, 160, 260, -120, -40)),
            builtIn("samsung-buds-fe", "Samsung Galaxy Buds FE", "crinacle", "In-ear", -280, listOf(40, -80, -160, -140, 40, 80, 160, 260, 120, -60)),
            builtIn("moondrop-chu-2", "Moondrop Chu II", "crinacle", "In-ear", -220, listOf(60, 20, -40, -60, 20, 40, 100, 160, -80, 40)),
            builtIn("moondrop-chu", "Moondrop Chu", "crinacle", "In-ear", -380, listOf(360, 240, 80, -20, -40, -60, -120, -160, -120, 40)),
            builtIn("moondrop-aria", "Moondrop Aria", "crinacle", "In-ear", -240, listOf(120, 40, -60, -80, 20, 60, 120, 180, -60, 80)),
            builtIn("moondrop-blessing-3", "Moondrop Blessing 3", "crinacle", "In-ear", -320, listOf(310, 180, 40, -40, -20, -40, -80, -110, 40, 60)),
            builtIn("moondrop-space-travel", "Moondrop Space Travel", "crinacle", "In-ear", -260, listOf(80, 20, -80, -100, 20, 80, 160, 240, 80, -40)),
            builtIn("truthear-hexa", "Truthear HEXA", "crinacle", "In-ear", -310, listOf(290, 160, 40, -40, -20, -20, 40, 80, -60, 40)),
            builtIn("truthear-zero-red", "Truthear x Crinacle ZERO:RED", "crinacle", "In-ear", -210, listOf(140, 60, -40, -60, 20, 40, 80, 140, 60, 40)),
            builtIn("truthear-hola", "Truthear HOLA", "crinacle", "In-ear", -250, listOf(80, 20, -60, -80, 20, 60, 140, 220, 120, 60)),
            builtIn("7hz-salnotes-zero", "7Hz Salnotes Zero", "crinacle", "In-ear", -340, listOf(320, 210, 60, -40, -20, -40, -80, -120, 40, 80)),
            builtIn("7hz-timeless", "7Hz Timeless", "crinacle", "In-ear", -260, listOf(80, -20, -110, -120, 20, 60, 140, 210, -120, 40)),
            builtIn("tangzu-waner", "Tangzu Wan'er S.G", "crinacle", "In-ear", -240, listOf(110, 40, -60, -80, 20, 40, 100, 180, 120, 60)),
            builtIn("kiwi-ears-cadenza", "Kiwi Ears Cadenza", "crinacle", "In-ear", -230, listOf(80, 20, -60, -80, 20, 60, 120, 180, -60, 40)),
            builtIn("kz-zsn-pro-x", "KZ ZSN Pro X", "crinacle", "In-ear", -380, listOf(60, -80, -180, -160, 80, 120, -220, -340, -260, -140)),
            builtIn("kz-zs10-pro", "KZ ZS10 Pro", "crinacle", "In-ear", -360, listOf(80, -60, -160, -140, 60, 100, -180, -310, -240, -120)),
            builtIn("koss-porta-pro", "Koss Porta Pro", "oratory1990", "On-ear", -480, listOf(460, 140, -180, -240, -40, 80, 240, 420, 320, 180)),
            builtIn("koss-ksc75", "Koss KSC75", "oratory1990", "On-ear", -590, listOf(580, 380, 120, -60, -80, -60, -140, -180, 60, 140)),
            builtIn("philips-shp9500", "Philips SHP9500", "oratory1990", "Over-ear", -560, listOf(550, 360, 140, -40, -60, -40, -80, -240, -180, 80)),
            builtIn("hifiman-sundara", "Hifiman Sundara", "oratory1990", "Over-ear", -480, listOf(470, 280, 80, -40, -60, 60, 180, 140, -120, 40)),
            builtIn("pixel-buds-pro", "Google Pixel Buds Pro", "crinacle", "In-ear", -360, listOf(80, -60, -160, -140, 60, 120, 240, 340, 160, -60)),
            builtIn("nothing-ear-2", "Nothing Ear (2)", "crinacle", "In-ear", -320, listOf(40, -80, -160, -140, 40, 100, 210, 290, -140, -80)),
            builtIn("beats-studio-pro", "Beats Studio Pro", "Rtings", "Over-ear", -340, listOf(160, 40, -120, -140, 40, 100, 210, 320, 140, -80)),
            builtIn("jbl-tune-720bt", "JBL Tune 720BT", "Rtings", "Over-ear", -320, listOf(80, -80, -160, -140, 40, 100, 190, 290, 140, -60)),
            builtIn("marshall-major-4", "Marshall Major IV", "Rtings", "On-ear", -420, listOf(120, -140, -280, -240, 40, 140, 280, 410, 180, -120)),
        )

    private fun builtIn(
        id: String,
        name: String,
        source: String,
        formFactor: String,
        preampMb: Int,
        bandLevelsMb: List<Int>,
    ) = AutoEqCatalogEntry(
        id = "autoeq-builtin-$id",
        name = name,
        source = source,
        formFactor = formFactor,
        preampMb = preampMb,
        bandLevelsMb = bandLevelsMb,
    )

    suspend fun loadOnlineIndex(context: Context): List<AutoEqCatalogEntry> =
        withContext(Dispatchers.IO) {
            cachedOnlineIndex?.let { return@withContext it }

            val cacheFile = File(context.cacheDir, INDEX_CACHE_FILE)
            val cachedText =
                if (cacheFile.isFile && (System.currentTimeMillis() - cacheFile.lastModified()) < INDEX_CACHE_MAX_AGE_MS) {
                    runCatching { cacheFile.readText(Charsets.UTF_8) }.getOrNull()
                } else {
                    null
                }

            val rawMarkdown =
                cachedText
                    ?: runCatching {
                        val req = Request.Builder().url("$AUTOEQ_RAW_BASE/INDEX.md").build()
                        httpClient.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use null
                            resp.body?.string()?.also { body ->
                                runCatching { cacheFile.writeText(body, Charsets.UTF_8) }
                            }
                        }
                    }.getOrNull()
                    ?: runCatching {
                        if (cacheFile.isFile) cacheFile.readText(Charsets.UTF_8) else null
                    }.getOrNull()
                    ?: return@withContext emptyList()

            val parsed = parseIndexMarkdown(rawMarkdown)
            if (parsed.isNotEmpty()) {
                cachedOnlineIndex = parsed
            }
            parsed
        }

    internal fun parseIndexMarkdown(markdown: String): List<AutoEqCatalogEntry> {
        val linkRegex = Regex("""^\s*-\s+\[([^\]]+)]\(\./([^)]+)\)""")
        val entries = ArrayList<AutoEqCatalogEntry>(4096)
        for (line in markdown.lineSequence()) {
            val match = linkRegex.find(line) ?: continue
            val name = match.groupValues[1].trim()
            val relPath = match.groupValues[2].trim().trimEnd('/')
            if (name.isBlank() || relPath.isBlank()) continue

            val segments = relPath.split("/")
            val source = decodeUrlSegment(segments.getOrNull(0).orEmpty()).ifBlank { "AutoEq" }
            val formRaw = decodeUrlSegment(segments.getOrNull(1).orEmpty())
            val formFactor =
                when {
                    formRaw.contains("in-ear", ignoreCase = true) -> "In-ear"
                    formRaw.contains("over-ear", ignoreCase = true) -> "Over-ear"
                    formRaw.contains("on-ear", ignoreCase = true) -> "On-ear"
                    formRaw.contains("earbud", ignoreCase = true) -> "Earbud"
                    else -> formRaw.replaceFirstChar { it.uppercase() }.ifBlank { "Headphone" }
                }

            entries.add(
                AutoEqCatalogEntry(
                    id = "autoeq-gh-${relPath.hashCode()}",
                    name = name,
                    source = source,
                    formFactor = formFactor,
                    relativePath = relPath,
                ),
            )
        }
        return entries
    }

    suspend fun resolveProfile(
        context: Context,
        entry: AutoEqCatalogEntry,
    ): EqProfile? =
        withContext(Dispatchers.IO) {
            entry.bandLevelsMb?.let { levels ->
                return@withContext EqProfile(
                    id = entry.id,
                    name = "${entry.name} (AutoEq)",
                    bandCenterFreqHz = TenBandEqAudioProcessor.BAND_FREQUENCIES_HZ.toList(),
                    bandLevelsMb = levels,
                    outputGainMb = entry.preampMb ?: 0,
                )
            }

            resolvedProfileCache[entry.id]?.let { return@withContext it }

            val relPath = entry.relativePath ?: return@withContext null
            val encodedName = encodePathSegment(entry.name)
            val candidateSuffixes =
                listOf(
                    "%20FixedBandEQ.txt",
                    "%20GraphicEQ.txt",
                    "%20ParametricEQ.txt",
                )

            for (suffix in candidateSuffixes) {
                val url = "$AUTOEQ_RAW_BASE/$relPath/$encodedName$suffix"
                val text =
                    runCatching {
                        val req = Request.Builder().url(url).build()
                        httpClient.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) resp.body?.string() else null
                        }
                    }.getOrNull()

                if (!text.isNullOrBlank()) {
                    val parsed = parseAutoEqText(name = "${entry.name} (AutoEq)", rawText = text, id = entry.id)
                    if (parsed != null) {
                        resolvedProfileCache[entry.id] = parsed
                        return@withContext parsed
                    }
                }
            }
            null
        }

    /**
     * Parses AutoEq `FixedBandEQ.txt`, `ParametricEQ.txt`, or `GraphicEQ.txt` into a 10-band
     * [EqProfile] aligned to ISO frequencies `31..16000 Hz`.
     */
    fun parseAutoEqText(
        name: String,
        rawText: String,
        id: String = "autoeq-${name.lowercase().replace(Regex("[^a-z0-9]+"), "-")}",
    ): EqProfile? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return null

        // 1. GraphicEQ: 20 3.2; 25 3.1; ...
        val graphicLine =
            trimmed
                .lineSequence()
                .firstOrNull { it.trimStart().startsWith("GraphicEQ:", ignoreCase = true) }
        if (graphicLine != null) {
            return parseGraphicEqLine(name = name, id = id, line = graphicLine)
        }

        // 2. FixedBandEQ / ParametricEQ
        val preampRegex = Regex("""Preamp:\s*([+-]?\d+(?:\.\d+)?)\s*dB""", RegexOption.IGNORE_CASE)
        val preampDb = preampRegex.find(trimmed)?.groupValues?.get(1)?.toDoubleOrNull()

        val filterRegex =
            Regex(
                """Filter\s+\d+:\s+ON\s+(\w+)\s+Fc\s+(\d+(?:\.\d+)?)\s*Hz\s+Gain\s+([+-]?\d+(?:\.\d+)?)\s*dB(?:\s+Q\s+(\d+(?:\.\d+)?))?""",
                RegexOption.IGNORE_CASE,
            )

        data class ParsedFilter(
            val type: String,
            val freqHz: Double,
            val gainDb: Double,
            val q: Double,
        )

        val filters =
            filterRegex
                .findAll(trimmed)
                .mapNotNull { m ->
                    val type = m.groupValues[1].uppercase()
                    val fc = m.groupValues[2].toDoubleOrNull() ?: return@mapNotNull null
                    val gain = m.groupValues[3].toDoubleOrNull() ?: return@mapNotNull null
                    val q = m.groupValues[4].toDoubleOrNull()?.takeIf { it > 0.0 } ?: 1.41
                    ParsedFilter(type, fc, gain, q)
                }.toList()

        if (filters.isEmpty()) return null

        val isoFreqs = TenBandEqAudioProcessor.BAND_FREQUENCIES_HZ

        // Check if this is already a 10-band FixedBandEQ aligned with ISO frequencies
        val exactBandMap = DoubleArray(TenBandEqAudioProcessor.BAND_COUNT)
        var exactMatches = 0
        if (filters.size == TenBandEqAudioProcessor.BAND_COUNT && filters.all { it.type == "PK" }) {
            for (i in isoFreqs.indices) {
                val target = isoFreqs[i].toDouble()
                val match = filters.firstOrNull { abs(it.freqHz - target) / target <= 0.08 }
                if (match != null) {
                    exactBandMap[i] = match.gainDb
                    exactMatches++
                }
            }
        }

        val bandGainsDb: List<Double> =
            if (exactMatches == TenBandEqAudioProcessor.BAND_COUNT) {
                exactBandMap.toList()
            } else {
                // Evaluate the combined frequency response of all parametric filters at each ISO center frequency
                isoFreqs.map { targetHz ->
                    var totalDb = 0.0
                    for (f in filters) {
                        totalDb += evaluateFilterResponseDb(f.type, f.freqHz, f.gainDb, f.q, targetHz.toDouble())
                    }
                    totalDb
                }
            }

        val bandLevelsMb =
            bandGainsDb.map { db ->
                (db * 100.0)
                    .roundToInt()
                    .coerceIn(TenBandEqAudioProcessor.MIN_BAND_LEVEL_MB, TenBandEqAudioProcessor.MAX_BAND_LEVEL_MB)
            }

        val effectivePreampMb =
            (preampDb ?: -(bandGainsDb.maxOrNull()?.coerceAtLeast(0.0) ?: 0.0))
                .let { (it * 100.0).roundToInt() }
                .coerceIn(TenBandEqAudioProcessor.MIN_PREAMP_MB, TenBandEqAudioProcessor.MAX_PREAMP_MB)

        return EqProfile(
            id = id,
            name = name,
            bandCenterFreqHz = isoFreqs.toList(),
            bandLevelsMb = bandLevelsMb,
            outputGainMb = effectivePreampMb,
        )
    }

    private fun parseGraphicEqLine(
        name: String,
        id: String,
        line: String,
    ): EqProfile? {
        val payload = line.substringAfter(':', "").trim()
        val points =
            payload
                .split(';')
                .mapNotNull { token ->
                    val parts = token.trim().split(Regex("""\s+"""))
                    if (parts.size < 2) return@mapNotNull null
                    val freq = parts[0].toDoubleOrNull() ?: return@mapNotNull null
                    val gain = parts[1].toDoubleOrNull() ?: return@mapNotNull null
                    if (freq <= 0.0) return@mapNotNull null
                    freq to gain
                }.sortedBy { it.first }

        if (points.size < 2) return null

        val isoFreqs = TenBandEqAudioProcessor.BAND_FREQUENCIES_HZ
        val gainsDb =
            isoFreqs.map { targetHz ->
                interpolateLogFrequency(points, targetHz.toDouble())
            }

        val bandLevelsMb =
            gainsDb.map { db ->
                (db * 100.0)
                    .roundToInt()
                    .coerceIn(TenBandEqAudioProcessor.MIN_BAND_LEVEL_MB, TenBandEqAudioProcessor.MAX_BAND_LEVEL_MB)
            }

        val maxPositiveDb = gainsDb.maxOrNull()?.coerceAtLeast(0.0) ?: 0.0
        val preampMb =
            (-maxPositiveDb * 100.0)
                .roundToInt()
                .coerceIn(TenBandEqAudioProcessor.MIN_PREAMP_MB, TenBandEqAudioProcessor.MAX_PREAMP_MB)

        return EqProfile(
            id = id,
            name = name,
            bandCenterFreqHz = isoFreqs.toList(),
            bandLevelsMb = bandLevelsMb,
            outputGainMb = preampMb,
        )
    }

    private fun interpolateLogFrequency(
        points: List<Pair<Double, Double>>,
        targetHz: Double,
    ): Double {
        if (targetHz <= points.first().first) return points.first().second
        if (targetHz >= points.last().first) return points.last().second

        val logTarget = ln(targetHz)
        for (i in 0 until points.lastIndex) {
            val (f0, g0) = points[i]
            val (f1, g1) = points[i + 1]
            if (targetHz in f0..f1) {
                val log0 = ln(f0)
                val log1 = ln(f1)
                val denom = (log1 - log0).takeIf { abs(it) > 1e-9 } ?: return g0
                val t = ((logTarget - log0) / denom).coerceIn(0.0, 1.0)
                return g0 + (g1 - g0) * t
            }
        }
        return points.last().second
    }

    /**
     * Evaluates the exact RBJ digital biquad magnitude response (in dB) of a peaking/shelf filter
     * at [evalFreqHz] (using Fs = 48 kHz) so ParametricEQ files convert cleanly to 10 ISO bands.
     */
    private fun evaluateFilterResponseDb(
        type: String,
        fc: Double,
        gainDb: Double,
        q: Double,
        evalFreqHz: Double,
    ): Double {
        if (abs(gainDb) < 0.01) return 0.0
        val fs = 48_000.0
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * fc.coerceIn(10.0, fs * 0.45) / fs
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * q.coerceAtLeast(0.1))

        val b0: Double
        val b1: Double
        val b2: Double
        val a0: Double
        val a1: Double
        val a2: Double

        when (type) {
            "LSC", "LS" -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
                b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
                b2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
                a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
                a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
                a2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha
            }
            "HSC", "HS" -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)
                b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
                b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)
                a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
                a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
                a2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha
            }
            else -> {
                // PK (Peaking EQ)
                b0 = 1.0 + alpha * a
                b1 = -2.0 * cosW0
                b2 = 1.0 - alpha * a
                a0 = 1.0 + alpha / a
                a1 = -2.0 * cosW0
                a2 = 1.0 - alpha / a
            }
        }

        val w = 2.0 * PI * evalFreqHz / fs
        val cosW = cos(w)
        val sinW = sin(w)
        val cos2W = cos(2.0 * w)
        val sin2W = sin(2.0 * w)

        val numRe = b0 + b1 * cosW + b2 * cos2W
        val numIm = -(b1 * sinW + b2 * sin2W)
        val denRe = a0 + a1 * cosW + a2 * cos2W
        val denIm = -(a1 * sinW + a2 * sin2W)

        val magSq = (numRe * numRe + numIm * numIm) / (denRe * denRe + denIm * denIm).coerceAtLeast(1e-18)
        return 10.0 * log10(magSq.coerceAtLeast(1e-18))
    }

    private fun decodeUrlSegment(segment: String): String =
        runCatching { URLDecoder.decode(segment, "UTF-8") }.getOrDefault(segment)

    private fun encodePathSegment(segment: String): String =
        runCatching {
            URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
        }.getOrDefault(segment.replace(" ", "%20"))
}

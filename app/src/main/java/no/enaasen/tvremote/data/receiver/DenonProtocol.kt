package no.enaasen.tvremote.data.receiver

import kotlin.math.roundToInt
import no.enaasen.tvremote.data.model.DynamicVolume
import no.enaasen.tvremote.data.model.MultEq
import no.enaasen.tvremote.data.model.ReceiverSound
import no.enaasen.tvremote.data.model.SoundChange
import no.enaasen.tvremote.data.model.VolumeLimit

/**
 * Text protocol spoken by Denon and Marantz receivers on TCP port 23. Volume
 * is on a 0–98 scale in 0.5 steps ("MV38" is 38, "MV375" is 37.5); here it is
 * kept as whole half-steps so 37.5 is 75.
 */
internal object DenonProtocol {
    const val PORT = 23

    /** "MV99" means the minimum ("---"), below "MV00". */
    private const val MINIMUM = "99"

    /** Parses the digits after "MV" or "MVMAX ", or null if they aren't a volume. */
    fun parseVolume(digits: String): Int? = when {
        digits == MINIMUM -> 0
        digits.length == 2 -> digits.toIntOrNull()?.times(2)
        digits.length == 3 && digits.endsWith('5') -> digits.take(2).toIntOrNull()?.let { it * 2 + 1 }
        else -> null
    }

    fun setVolumeCommand(halfSteps: Int): String {
        val whole = (halfSteps / 2).toString().padStart(2, '0')
        return if (halfSteps % 2 == 0) "MV$whole" else "MV${whole}5"
    }

    /** The next volume [step] half-steps away, snapped to multiples of [step]. */
    fun stepVolume(current: Int, step: Int, up: Boolean, max: Int): Int {
        val next = if (up) (current / step + 1) * step else ((current + step - 1) / step - 1) * step
        return next.coerceIn(0, max)
    }

    const val DYNAMIC_VOLUME_QUERY = "PSDYNVOL ?"

    /** Parses what follows "PSDYNVOL " in either the old (DAY/EVE/NGT) or the new (LIT/MED/HEV) vocabulary. */
    fun parseDynamicVolume(code: String): DynamicVolume? = when (code.trim()) {
        "OFF" -> DynamicVolume.Off
        "DAY", "LIT" -> DynamicVolume.Light
        "EVE", "MED" -> DynamicVolume.Medium
        "NGT", "HEV" -> DynamicVolume.Heavy
        else -> null
    }

    fun dynamicVolumeCommand(mode: DynamicVolume, newVocabulary: Boolean): String = "PSDYNVOL " + when (mode) {
        DynamicVolume.Off -> "OFF"
        DynamicVolume.Light -> if (newVocabulary) "LIT" else "DAY"
        DynamicVolume.Medium -> if (newVocabulary) "MED" else "EVE"
        DynamicVolume.Heavy -> if (newVocabulary) "HEV" else "NGT"
    }

    /** True when [code] belongs to the newer vocabulary, which decides what to send. */
    fun isNewDynamicVolumeVocabulary(code: String) = code.trim() in setOf("LIT", "MED", "HEV")

    /** Asks for the main zone's volume settings, the limit among them. */
    const val VOLUME_SETTINGS_QUERY = "SSVCTZMA ?"

    /** Parses what follows "SSVCTZMALIM ": "OFF", or the limit on the volume scale such as "060". */
    fun parseVolumeLimit(code: String): VolumeLimit? {
        val value = code.trim()
        if (value == "OFF") return VolumeLimit.Off
        val halfSteps = value.toIntOrNull()?.times(2) ?: return null
        return VolumeLimit.entries.find { it.halfSteps == halfSteps }
    }

    fun volumeLimitCommand(limit: VolumeLimit): String =
        "SSVCTZMALIM " + (limit.halfSteps?.let { (it / 2).toString().padStart(3, '0') } ?: "OFF")

    /** What to ask for to learn all of [ReceiverSound]. */
    val SOUND_QUERIES = listOf("PSMULTEQ: ?", "PSDYNEQ ?", "PSREFLEV ?", "PSCINEMA EQ. ?", "CV?")

    private val multEqCodes = mapOf(
        MultEq.Audyssey to "AUDYSSEY",
        MultEq.BypassFrontLeftRight to "BYP.LR",
        MultEq.Flat to "FLAT",
        MultEq.Manual to "MANUAL",
        MultEq.Off to "OFF",
    )

    /** Channel levels use the volume's number format, with 50 as 0 dB. */
    private const val CHANNEL_ZERO_HALF_STEPS = 100

    /** [sound] updated by [line], or unchanged if the line says nothing about it. */
    fun parseSound(line: String, sound: ReceiverSound): ReceiverSound {
        fun value(prefix: String) = if (line.startsWith(prefix)) line.removePrefix(prefix).trim() else null
        fun onOff(code: String) = when (code) {
            "ON" -> true
            "OFF" -> false
            else -> null
        }
        value("PSMULTEQ:")?.let { code ->
            return sound.copy(multEq = multEqCodes.entries.find { it.value == code }?.key ?: sound.multEq)
        }
        value("PSDYNEQ ")?.let { return sound.copy(dynamicEq = onOff(it) ?: sound.dynamicEq) }
        value("PSREFLEV ")?.let { code ->
            return sound.copy(referenceOffset = code.toIntOrNull() ?: sound.referenceOffset)
        }
        value("PSCINEMA EQ.")?.let { return sound.copy(cinemaEq = onOff(it) ?: sound.cinemaEq) }
        value("CVC ")?.let { code ->
            val level = parseVolume(code)?.minus(CHANNEL_ZERO_HALF_STEPS)
            return sound.copy(centerHalfDb = level ?: sound.centerHalfDb)
        }
        return sound
    }

    fun soundCommand(change: SoundChange): String = when (change) {
        is SoundChange.Equalizer -> "PSMULTEQ:" + multEqCodes.getValue(change.multEq)
        is SoundChange.DynamicEq -> "PSDYNEQ " + if (change.on) "ON" else "OFF"
        is SoundChange.ReferenceOffset -> "PSREFLEV ${change.db}"
        is SoundChange.CinemaEq -> "PSCINEMA EQ." + if (change.on) "ON" else "OFF"
        is SoundChange.CenterLevel ->
            "CVC " + setVolumeCommand(CHANNEL_ZERO_HALF_STEPS + change.halfDb).removePrefix("MV")
    }

    const val HTTP_PORT = 80
    const val HTTP_STATUS_PATH = "/goform/formMainZone_MainZoneXml.xml"

    /** The same command strings as on port 23, sent as a query to the receiver's web interface. */
    fun httpCommandPath(command: String) = "/goform/formiPhoneAppDirect.xml?${command.replace(" ", "%20")}"

    private val httpVolume = Regex("<MasterVolume>\\s*<value>([^<]*)</value>")
    private val httpVolumeDisplay = Regex("<VolumeDisplay>\\s*<value>([^<]*)</value>")
    private val httpMute = Regex("<Mute>\\s*<value>([^<]*)</value>")

    /**
     * Volume in half-steps from the web interface's status XML, or null if it has none.
     * The web interface shows dB relative to 80 ("-40.0" is 40) unless it is set to absolute.
     */
    fun parseHttpVolume(xml: String): Int? {
        val raw = httpVolume.find(xml)?.groupValues?.get(1)?.trim() ?: return null
        if (raw.startsWith("--")) return 0
        val value = raw.toDoubleOrNull() ?: return null
        val absolute = httpVolumeDisplay.find(xml)?.groupValues?.get(1)?.trim().equals("Absolute", ignoreCase = true)
        return ((if (absolute) value else value + 80) * 2).roundToInt().coerceIn(0, 196)
    }

    /** Mute state from the web interface's status XML, or null if it has none. */
    fun parseHttpMute(xml: String): Boolean? =
        when (httpMute.find(xml)?.groupValues?.get(1)?.trim()?.lowercase()) {
            "on" -> true
            "off" -> false
            else -> null
        }
}

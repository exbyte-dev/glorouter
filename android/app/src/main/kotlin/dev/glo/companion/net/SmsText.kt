package dev.glo.companion.net

/**
 * What an SMS will cost: GSM7 (160 characters a part) or Unicode (70). This
 * is decided by the network, not the router, so it holds on any hardware.
 */
object SmsText {

    /**
     * GSM 03.38 basic set, lifted verbatim (via the Python) from the device's
     * own GSM7_Table. A message made only of these goes out as GSM7, 160
     * characters per part; anything else is UNICODE at 70 per part.
     */
    private val GSM7_CHARS: Set<Char> = (
        "\n\u000c\r !\"#$%&'()*+,-./0123456789:;<=>?@" +
            "ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_" +
            "abcdefghijklmnopqrstuvwxyz{|}~" +
            "\u00a0¡£¤¥§¿ÄÅÆÇÉÑÖØÜßàäåæèéìñòöøùüΓΔΘΛΞΠΣΦΨΩ€"
        ).toSet()

    fun isGsm7(text: String): Boolean = text.all { it in GSM7_CHARS }

    /**
     * How many SMS parts a body will cost, and how many characters each holds.
     * Single parts hold 160/70; concatenated parts lose room to the header and
     * hold 153/67. Shown under the compose field, because the web dashboard's
     * users were surprised by the cost of one foreign character.
     */
    fun smsParts(text: String): Pair<Int, Int> {
        val gsm = isGsm7(text)
        val single = if (gsm) 160 else 70
        val multi = if (gsm) 153 else 67
        val length = text.length
        return when {
            length == 0 -> 0 to single
            length <= single -> 1 to single
            else -> ((length + multi - 1) / multi) to multi
        }
    }
}

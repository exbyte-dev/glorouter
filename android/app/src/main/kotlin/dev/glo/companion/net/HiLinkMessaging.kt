package dev.glo.companion.net

import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * SMS and USSD on HiLink, ported from `GloClient.get_sms_list`, `send_sms`,
 * `delete_sms` and `ussd_send` in glorouter/client.py.
 */

data class SmsMessage(
    val id: String,
    val number: String,
    val text: String,
    /** `YYYY-MM-DD HH:MM`, or the device's raw string if it would not parse. */
    val date: String,
    val unread: Boolean,
    val outgoing: Boolean,
)

enum class UssdState { COMPLETE, PROMPT, ERROR, TIMEOUT }

data class UssdResult(val text: String, val state: UssdState)

/** Poll timing for USSD; tests shrink it to nothing. */
data class PollTiming(val intervalMs: Long, val attempts: Int) {
    companion object {
        /** Once a second for fifteen seconds, as glorouter does. */
        val USSD = PollTiming(1_000, 15)
    }
}

// --- SMS --------------------------------------------------------------------

private const val BOX_INBOX = 1
private const val BOX_SENT = 2

/** The inbox and sent messages together, newest first. */
suspend fun HiLinkClient.smsList(limit: Int = HiLinkProtocol.SMS_PAGE_SIZE): List<SmsMessage> {
    ensureAuth()
    val inbox = smsBox(BOX_INBOX, limit)
    // Sent items are a nicety the Python does not read; a firmware that
    // refuses the outbox should not cost anyone their inbox.
    val sent = runCatching { smsBox(BOX_SENT, limit) }.getOrDefault(emptyList())
    return (inbox + sent).sortedByDescending { it.date }.take(limit)
}

private suspend fun HiLinkClient.smsBox(box: Int, limit: Int): List<SmsMessage> {
    val response = post(
        HiLinkProtocol.SMS_LIST,
        HiLinkXml.request(
            "PageIndex" to 1, "ReadCount" to limit, "BoxType" to box,
            "SortType" to 0, "Ascending" to 0, "UnreadPreferred" to 0,
        ),
        what = "The router would not list messages",
    )
    val messages = response.child("Messages")?.all("Message").orEmpty()
    return messages.map { m ->
        SmsMessage(
            id = m["Index"],
            number = m["Phone"].ifEmpty { "Unknown" },
            text = HiLinkText.unescape(m["Content"]),
            date = HiLinkText.shortDate(m["Date"]),
            unread = box == BOX_INBOX && m["Smstat"] == HiLinkProtocol.SMS_UNREAD,
            outgoing = box == BOX_SENT,
        )
    }
}

/**
 * Sends one message. The request uses the standard HiLink shape, with the
 * recipient nested as `<Phones><Phone>…</Phone></Phones>`.
 */
suspend fun HiLinkClient.smsSend(number: String, text: String) {
    val to = number.trim()
    val body = text.trim()
    if (to.isEmpty()) throw SmsFailed("Enter a number to send to.")
    if (body.isEmpty()) throw SmsFailed("The message is empty.")
    ensureAuth()
    val response = post(
        HiLinkProtocol.SMS_SEND,
        HiLinkXml.request(
            "Index" to -1,
            "Phones" to RawXml("<Phone>${HiLinkXml.escape(to)}</Phone>"),
            "Sca" to "",
            "Content" to body,
            "Length" to body.length,
            "Reserved" to 1,
            "Date" to LocalDateTime.now().format(SEND_DATE),
        ),
        what = "The router would not send the message",
    )
    if (response.text != HiLinkProtocol.OK) throw SmsFailed("The router did not confirm the message was sent.")
}

private val SEND_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

suspend fun HiLinkClient.smsMarkRead(ids: Collection<String>): Int {
    ensureAuth()
    validIds(ids).forEach { id ->
        post(HiLinkProtocol.SMS_SET_READ, HiLinkXml.request("Index" to id), what = "The router would not mark the message read")
    }
    return ids.size
}

/** Permanent. One request per message, as glorouter does it. */
suspend fun HiLinkClient.smsDelete(ids: Collection<String>): Int {
    ensureAuth()
    validIds(ids).forEach { id ->
        post(HiLinkProtocol.SMS_DELETE, HiLinkXml.request("Index" to id), what = "The router would not delete the message")
    }
    return ids.size
}

/** Indexes are numbers; anything else is refused before a delete goes out. */
private fun validIds(ids: Collection<String>): List<String> {
    val clean = ids.map { it.trim() }
    if (clean.isEmpty()) throw SmsFailed("No messages were selected.")
    clean.forEach { if (it.isEmpty() || !it.all(Char::isDigit)) throw SmsFailed("Invalid message id \"$it\".") }
    return clean
}

// --- USSD -------------------------------------------------------------------

/**
 * Sends a code (or a menu reply: on HiLink a reply is just another send
 * within the open session) and polls for the network's answer.
 */
suspend fun HiLinkClient.ussdSend(code: String, timing: PollTiming = PollTiming.USSD): UssdResult {
    ensureAuth()
    post(
        HiLinkProtocol.USSD_SEND,
        HiLinkXml.request("content" to code.trim(), "codeType" to "CodeTypeRequest", "timeout" to ""),
        what = "The router would not send the USSD code",
    )
    repeat(timing.attempts) {
        delay(timing.intervalMs)
        try {
            val content = get(HiLinkProtocol.USSD_GET, what = "USSD failed")["content"]
            val text = HiLinkText.unescape(content)
            return UssdResult(text, if (HiLinkText.looksLikeMenu(text)) UssdState.PROMPT else UssdState.COMPLETE)
        } catch (e: HiLinkError) {
            if (e.code != HiLinkProtocol.ERR_USSD_IN_PROGRESS) return UssdResult("error ${e.code}", UssdState.ERROR)
        }
    }
    return UssdResult("", UssdState.TIMEOUT)
}

/** Ends the USSD session on the network side. */
suspend fun HiLinkClient.ussdRelease() {
    get(HiLinkProtocol.USSD_RELEASE, what = "The router would not end the USSD session")
}

internal object HiLinkText {
    private val NUMERIC = Regex("&#(x?[0-9a-fA-F]+);")

    /**
     * The XML parser already decodes one layer of entities. The firmware
     * escapes content again on top, which `html.unescape` undoes in the Python.
     */
    fun unescape(value: String): String = NUMERIC.replace(
        value.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'"),
    ) { m ->
        val raw = m.groupValues[1]
        val code = if (raw.startsWith("x") || raw.startsWith("X")) raw.drop(1).toIntOrNull(16) else raw.toIntOrNull()
        code?.let { String(Character.toChars(it)) } ?: m.value
    }.replace("&amp;", "&")

    /** `2026-11-26 09:41:10` → `2026-11-26 09:41`. */
    fun shortDate(raw: String): String =
        Regex("""^(\d{4}-\d{2}-\d{2} \d{2}:\d{2})(:\d{2})?$""").find(raw.trim())?.groupValues?.get(1) ?: raw

    /**
     * HiLink does not say whether the network wants a reply, so this guesses
     * from the shape of the text: two or more numbered options. Getting it
     * wrong only changes whether the reply box is offered first.
     */
    fun looksLikeMenu(text: String): Boolean =
        text.lines().count { Regex("""^\s*\d{1,2}\s*[.):\-]""").containsMatchIn(it) } >= 2
}

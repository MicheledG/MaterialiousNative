package it.micheledg.materialious.network

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** `q`: a Quick Connect sign-in code. `p`: the code that links a phone to a TV remote. */
enum class LinkKind(val wire: String) { SignIn("q"), Remote("p") }

class LinkTarget(val kind: LinkKind, val code: String) {
    // The code is a credential for five minutes: it never reaches a log through toString.
    override fun toString() = "LinkTarget($kind)"
}

/** A `/link` address that came from a camera or a browser, with the server it names. */
class ReceivedLink(val origin: String, val target: LinkTarget) {
    override fun toString() = "ReceivedLink($origin, ${target.kind})"
}

/**
 * The address a QR code carries, `<origin>/link?c=<code>&k=<kind>`, and how it is read back. Mirrors the web client's
 * `qr/linkUrl.ts`: only the short-lived code and the kind of flow travel in the address, never a key, token or name.
 */
object QrLink {
    const val PATH = "/link"
    private val codePattern = Regex("^[0-9A-HJKMNP-TV-Z]{8}$")

    /** Upper case, no separators, look-alikes folded: how both servers read a typed code. */
    fun normalizeCode(code: String): String = code.uppercase()
        .replace(Regex("[^0-9A-Z]"), "")
        .replace(Regex("[IL]"), "1")
        .replace("O", "0")

    fun build(origin: String, kind: LinkKind, code: String): String =
        "${origin.trimEnd('/')}$PATH?c=${URLEncoder.encode(normalizeCode(code), "UTF-8")}&k=${kind.wire}"

    /** The kind and code in a `/link` address (or just its query string); null for anything else. */
    fun parse(input: String): LinkTarget? {
        var query = input
        val mark = input.indexOf('?')
        if (mark >= 0) query = input.substring(mark + 1)
        val hash = query.indexOf('#')
        if (hash >= 0) query = query.substring(0, hash)
        val params = query.split('&').filter { it.isNotEmpty() }.associate {
            decode(it.substringBefore('=')) to decode(it.substringAfter('=', ""))
        }
        val kind = LinkKind.entries.firstOrNull { it.wire == params["k"] } ?: return null
        val code = normalizeCode(params["c"].orEmpty())
        return if (codePattern.matches(code)) LinkTarget(kind, code) else null
    }

    /** `ABCD-EFGH`, the way a code is read aloud and typed. */
    fun format(code: String): String = if (code.length == 8) "${code.substring(0, 4)}-${code.substring(4)}" else code

    /** `scheme://host[:port]` in lower case with a default port dropped; null when [address] has no host. */
    fun originOf(address: String): String? {
        val uri = runCatching { URI(address.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val port = uri.port.takeIf { it != -1 && !(it == 443 && scheme == "https") && !(it == 80 && scheme == "http") }
        return if (port == null) "$scheme://$host" else "$scheme://$host:$port"
    }

    /**
     * A `/link` address read for this device. Anything that is not exactly the link path of one of the [accepted] servers
     * (the ones this device has an account on, or the default one) is ignored, so a link made up for another server cannot
     * make the app talk to it.
     */
    fun receive(address: String, accepted: Collection<String>): ReceivedLink? {
        val uri = runCatching { URI(address.trim()) }.getOrNull() ?: return null
        if (uri.rawPath?.trimEnd('/') != PATH) return null
        val origin = originOf(address) ?: return null
        if (accepted.none { originOf(it) == origin }) return null
        val target = parse(uri.rawQuery.orEmpty()) ?: return null
        return ReceivedLink(origin, target)
    }

    private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
}

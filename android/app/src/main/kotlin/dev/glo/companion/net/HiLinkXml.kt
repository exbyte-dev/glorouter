package dev.glo.companion.net

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

/**
 * The router speaks small XML documents: `<response>…</response>` on
 * success, `<error><code>…</code></error>` on failure, and a bare
 * `<response>OK</response>` for most writes.
 *
 * javax.xml rather than android.util.Xml because it is real on the JVM too,
 * so every parse is unit-testable without a device.
 */
data class XmlNode(val name: String, val text: String, val children: List<XmlNode>) {
    fun child(name: String): XmlNode? = children.firstOrNull { it.name == name }
    fun all(name: String): List<XmlNode> = children.filter { it.name == name }

    /** Text of a direct child, or "" when absent. */
    operator fun get(name: String): String = child(name)?.text.orEmpty()

    /** Direct children as name -> text, for flat records. */
    fun flat(): Map<String, String> = children.associate { it.name to it.text }
}

internal object HiLinkXml {

    private val factory = DocumentBuilderFactory.newInstance().apply {
        // Nothing the router sends needs a DTD, and refusing them closes off
        // entity expansion entirely.
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        isExpandEntityReferences = false
        isNamespaceAware = false
    }

    /** Parses a document, or null when the body is not XML at all. */
    fun parse(body: String): XmlNode? {
        val trimmed = body.trim()
        if (!trimmed.startsWith("<")) return null
        return runCatching {
            val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(trimmed)))
            convert(doc.documentElement)
        }.getOrNull()
    }

    private fun convert(element: Element): XmlNode {
        val children = mutableListOf<XmlNode>()
        val text = StringBuilder()
        val nodes = element.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            when (node.nodeType) {
                Node.ELEMENT_NODE -> children += convert(node as Element)
                Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> text.append(node.nodeValue)
            }
        }
        return XmlNode(element.tagName, if (children.isEmpty()) text.toString().trim() else "", children)
    }

    fun escape(value: String): String = buildString(value.length) {
        for (c in value) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#x27;")
                else -> append(c)
            }
        }
    }

    /** `<request><k>v</k>…</request>`, values escaped. Nested values pass through as XML. */
    fun request(vararg fields: Pair<String, Any>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><request>")
        for ((key, value) in fields) {
            append('<').append(key).append('>')
            when (value) {
                is RawXml -> append(value.xml)
                else -> append(escape(value.toString()))
            }
            append("</").append(key).append('>')
        }
        append("</request>")
    }
}

/** A pre-built XML fragment, inserted into a request unescaped. */
@JvmInline
value class RawXml(val xml: String)

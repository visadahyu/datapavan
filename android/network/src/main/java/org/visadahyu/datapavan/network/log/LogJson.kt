package org.visadahyu.datapavan.network.log

/**
 * The debug builds' `log-json` lines (the A40 real-apps lab; scripts/real-apps/FORMAT.md, section 2): one JSON object a
 * record, every property by its Kotlin name in the order the format fixes, the integer codes as the log's own. It
 * exists to export the log, and only the debug dump writes it, to a file of the app's, never to the dump itself.
 */
object LogJson {
    /** Whether [record]'s span overlaps the window from [from] to [to], in milliseconds since 1970, both included. */
    fun overlaps(record: LogRecord, from: Long, to: Long): Boolean = record.start <= to && record.end >= from

    /** [record] as one line of JSON, without its line's end. */
    fun line(record: LogRecord): String = when (record) {
        is LogRecord.Segment -> json(
            "kind" to "segment",
            "flow" to record.flow,
            "uid" to record.uid,
            "start" to record.start,
            "end" to record.end,
            "up" to record.up,
            "down" to record.down,
            "wireUp" to record.wireUp,
            "wireDown" to record.wireDown,
            "protocol" to record.protocol,
            "outcome" to record.outcome,
            "namedBy" to record.namedBy,
            "ech" to record.ech,
            "dns" to record.dns,
            "continues" to record.continues,
            "cameIn" to record.cameIn,
            "address" to record.address.hostAddress,
            "port" to record.port,
            "asn" to record.asn,
            "network" to record.network,
            "name" to record.name,
            "resolver" to record.resolver,
            "dnsName" to record.dnsName,
            "state" to record.state,
            "via" to record.via,
            "tunnel" to record.tunnel,
            "proxy" to record.proxy?.let(::proxy),
            "blockedSdk" to record.blockedSdk,
            "blocked" to record.blocked,
            "cut" to record.cut,
        )
        is LogRecord.Lookups -> json(
            "kind" to "lookups",
            "uid" to record.uid,
            "start" to record.start,
            "end" to record.end,
            "count" to record.count,
            "wireUp" to record.wireUp,
            "wireDown" to record.wireDown,
            "state" to record.state,
        )
    }

    /** A proxy as an object of every property, its two derived ones last. */
    private fun proxy(proxy: LogRecord.Proxy) = Json(
        json(
            "kind" to proxy.kind,
            "setting" to proxy.setting,
            "password" to proxy.password,
            "outsideMaker" to proxy.outsideMaker,
            "asked" to proxy.asked,
            "askedPort" to proxy.askedPort,
            "proxyName" to proxy.proxyName,
            "organisation" to proxy.organisation,
            "cover" to proxy.cover,
            "leftOut" to proxy.leftOut,
            "trackers" to ids(proxy.trackers),
            "local" to proxy.local,
            "unsure" to proxy.unsure,
            "sureTrackers" to proxy.sureTrackers?.let(::ids),
            "declared" to proxy.declared,
            "kept" to proxy.kept,
        ),
    )

    private fun ids(ids: List<Int>) = Json(ids.joinToString(",", "[", "]"))

    /** U+2028 and U+2029, escaped too, as JavaScript once read them as line ends. */
    private const val LINE_SEPARATOR = 0x2028
    private const val PARAGRAPH_SEPARATOR = 0x2029

    /** JSON already written, put in as it is. */
    private class Json(val text: String)

    private fun json(vararg fields: Pair<String, Any?>): String = fields.joinToString(",", "{", "}") { (key, value) ->
        "${quoted(key)}:${value(value)}"
    }

    private fun value(value: Any?): String = when (value) {
        null -> "null"
        is Json -> value.text
        is String -> quoted(value)
        is Boolean, is Int, is Long -> value.toString()
        else -> throw IllegalArgumentException("no JSON for ${value.javaClass.name}")
    }

    /** [text] as a JSON string: quotes, backslashes and control characters escaped, everything else as it is. */
    private fun quoted(text: String): String = buildString(text.length + 2) {
        append('"')
        for (c in text) {
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                c == '\t' -> append("\\t")
                c < ' ' || c.code == LINE_SEPARATOR || c.code == PARAGRAPH_SEPARATOR -> append('\\').append('u').append(c.code.toString(16).padStart(4, '0'))
                else -> append(c)
            }
        }
        append('"')
    }
}

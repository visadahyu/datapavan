package org.visadahyu.datapavan.network.ui

/**
 * Which line the network screen shows under the routes where Android does not say which app a lookup is for (ADR 0058,
 * decision 8): every app's lookups then go through the default tunnel, or by Datapavan's encrypted way, not each by its
 * own app's way. With "Only Oblivious DoH" they go by Oblivious DoH alone, those of the tunnels' apps too.
 */
internal object UnnamedLookups {
    enum class Line {
        TUNNEL_ANDROID_10, TUNNEL_THIS_PHONE, TOOL_ANDROID_10, TOOL_THIS_PHONE, BOTH_ANDROID_10, BOTH_THIS_PHONE,

        /** With "Only Oblivious DoH", whatever carries apps; the next where a tunnel does; the last in its pause. */
        ONLY_ODOH_ANDROID_10, ONLY_ODOH_THIS_PHONE, ONLY_ODOH_TUNNEL, ONLY_ODOH_PAUSED,

        /**
         * Android 10 is no longer asked whose a connection is, and every one goes through the tool, each lookup with it, and the
         * tool's own to the network (ADR 0066, decision 5): the stop's own line in place of each of these, which are false then.
         */
        STOPPED_TOOL,
    }

    /** "Only Oblivious DoH" as the engine has it. */
    enum class OnlyOdoh { OFF, ON, PAUSED }

    /** Every line shown, in order: [line]'s, or with "Only Oblivious DoH" ([only]) its own; after the stop with a tool that alone. */
    fun lines(sdk: Int, onlyResolverAsks: Boolean, tunnelCarries: Boolean, toolCarries: Boolean, only: OnlyOdoh, stoppedTool: Boolean): List<Line> {
        val line = line(sdk, onlyResolverAsks, tunnelCarries, toolCarries) ?: return emptyList()
        if (stoppedTool) return listOf(Line.STOPPED_TOOL)
        if (only == OnlyOdoh.OFF) return listOf(line)
        return listOfNotNull(
            if (sdk <= ANDROID_10) Line.ONLY_ODOH_ANDROID_10 else Line.ONLY_ODOH_THIS_PHONE,
            Line.ONLY_ODOH_PAUSED.takeIf { only == OnlyOdoh.PAUSED },
            Line.ONLY_ODOH_TUNNEL.takeIf { tunnelCarries },
        )
    }

    /**
     * The line, or none: on Android 10 ([sdk] 29) always, whose resolver sends every app's lookup from its own UID
     * (DnsResolver keeps it so on Android 10 on purpose); on a newer phone only where the engine saw lookups to the
     * network part's DNS address come from Android's resolver alone in the last minute ([onlyResolverAsks]), as a
     * maker's `enforceDnsUid` has them; and only while a tunnel ([tunnelCarries]) or the tool ([toolCarries]) carries
     * some apps. A tunnel's way is named first: such lookups go through the default tunnel while any app does (decision 3).
     * While the tool carries apps too, the line says where they go while the tunnel does not answer: by decision 4's way,
     * through the tool and, for the tool's own server names, in plain (the translation round's review, 2026-12-10).
     */
    fun line(sdk: Int, onlyResolverAsks: Boolean, tunnelCarries: Boolean, toolCarries: Boolean): Line? {
        val android10 = sdk <= ANDROID_10
        if (!android10 && !onlyResolverAsks) return null
        return when {
            tunnelCarries && toolCarries -> if (android10) Line.BOTH_ANDROID_10 else Line.BOTH_THIS_PHONE
            tunnelCarries -> if (android10) Line.TUNNEL_ANDROID_10 else Line.TUNNEL_THIS_PHONE
            toolCarries -> if (android10) Line.TOOL_ANDROID_10 else Line.TOOL_THIS_PHONE
            else -> null
        }
    }

    /** Android 10's API level (Q), the network part's lowest. */
    private const val ANDROID_10 = 29
}

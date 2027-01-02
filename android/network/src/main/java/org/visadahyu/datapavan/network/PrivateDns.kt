package org.visadahyu.datapavan.network

import android.net.LinkProperties

/**
 * Private DNS as Android applies it to the apps on the network part's network (W3, docs/DESIGN.md 13.2). Android
 * applies the setting to a VPN's network too: in strict mode it sends every app's lookups encrypted
 * to the chosen provider, through the network part's tunnel but past the network part's resolver, so the network part
 * reads no names from them. The network part does not undo that, since it never lowers what the phone had; it says so
 * instead.
 */
sealed interface PrivateDns {
    /** The network part reads the lookups: Private DNS is off, or on "automatic" without a server that encrypts. */
    data object Plain : PrivateDns

    /**
     * On "automatic", and the network's DNS server answers DNS over TLS: Android's lookups pass
     * through the network part still encrypted, on to that server.
     */
    data object Network : PrivateDns

    /** Set to the provider [host]: Android's lookups go there encrypted. */
    data class Strict(val host: String) : PrivateDns

    /**
     * What Android's own setting says ([PrivateDnsSetting]): the [provider] the user set, or null where it is off or on "automatic". The
     * name is the user's choice, so this prints as no more than what it is.
     */
    data class Setting(val provider: String?) {
        override fun toString(): String = if (provider == null) "no provider" else "a provider"

        companion object {
            /**
             * From the values of the setting's keys, as Android 10 to 17 read them (`DnsManager`, `ConnectivitySettingsUtils`): [mode], and
             * [default] where that is empty; where both are, "automatic". Mode "hostname" without a name is off. Null for any other word, of
             * which AOSP knows none: the setting then says nothing here, and the networks' properties answer.
             */
            fun of(mode: String?, default: String?, specifier: String?): Setting? = when (mode.orEmpty().ifEmpty { default.orEmpty() }) {
                "hostname" -> Setting(specifier?.ifEmpty { null })
                "off", "opportunistic", "" -> Setting(null)
                else -> null
            }
        }
    }

    companion object {
        /**
         * What Private DNS is on a network whose link properties are [own]. Android's own [setting] goes first, null where it could not be read:
         * Android applies a provider to every network that carries the internet, an app's VPN too (Android 10 to 17), but may write a new
         * network's properties before it has the provider for it, and the name comes in only as it next writes them (seen on Android 16,
         * 2 January 2027; that part of Android also comes by Play's system updates). Where the provider's name has no answer, nothing does.
         *
         * A provider in [own] counts where the setting has none: Android wrote it there from what it gave its resolver for that very
         * network, which up to Android 16 can outlast the setting, when the look-up of the provider's name ends after the change. The
         * provider of [beneath], the network beneath a VPN, stands in only for a setting that could not be read. Whether a server encrypts on
         * "automatic" is said by [own] alone.
         */
        fun of(setting: Setting?, own: LinkProperties?, beneath: LinkProperties? = null): PrivateDns =
            of(setting, own?.privateDnsServerName, own?.isPrivateDnsActive == true, beneath?.privateDnsServerName)

        /** The same, by the values alone. */
        internal fun of(setting: Setting?, host: String?, active: Boolean, beneathHost: String?): PrivateDns {
            val provider = setting?.provider ?: host ?: beneathHost.takeIf { setting == null }
            return when {
                provider != null -> Strict(provider)
                active -> Network
                else -> Plain
            }
        }
    }
}

package net.wzmn.wrappli.webmanifest

/**
 * How an app reaches the internet, when not simply as the phone does: through a proxy ([ProxyAddress], as
 * written in the settings; "" for none), with the user name and password it asks for; and the DNS server
 * it looks sites up at ([DnsServer]; "" for the phone's).
 */
class RouteSettings(
    val proxy: String = "", val user: String = "", val password: String = "", val dns: String = "",
    /** The proxy has a login, but it has not reached the app yet: just installed, which brings all the rest. */
    val awaitsLogin: Boolean = false,
) {
    /** Nothing set: the phone's own connection, as always. */
    val isPhones get() = proxy.isBlank() && dns.isBlank()

    // By value: the app compares its settings to notice a change. The text leaves the login out.
    override fun equals(other: Any?) = other is RouteSettings && other.proxy == proxy && other.user == user && other.password == password && other.dns == dns && other.awaitsLogin == awaitsLogin
    override fun hashCode() = listOf(proxy, user, password, dns).hashCode()
    override fun toString() = "RouteSettings($proxy, $dns)"
}

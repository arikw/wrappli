package net.wzmn.wrappli.manager

import android.content.Context
import android.content.pm.verify.domain.DomainVerificationUserState
import android.os.Build

/**
 * Which of an app's link addresses the user turned on in Android ("Open by default"): Android 12+
 * keeps it per app and address, and lets Wrappli read it for the apps it can see.
 */
object LinkApproval {
    enum class State { ON, OFF, NOT_IN_APP }

    /** Address → state, or null when Android does not tell (before Android 12, app not installed). */
    fun states(ctx: Context, pkg: String): Map<String, State>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return try {
            val user = ctx.getSystemService(android.content.pm.verify.domain.DomainVerificationManager::class.java)
                ?.getDomainVerificationUserState(pkg) ?: return null
            user.hostToStateMap.mapKeys { it.key.lowercase() }.mapValues { (_, v) ->
                if (v == DomainVerificationUserState.DOMAIN_STATE_SELECTED || v == DomainVerificationUserState.DOMAIN_STATE_VERIFIED) State.ON else State.OFF
            }
        } catch (_: Exception) {
            null
        }
    }

    fun of(states: Map<String, State>?, host: String): State? =
        states?.let { it[host.lowercase()] ?: State.NOT_IN_APP }
}

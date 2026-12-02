package com.admoai.sdk.interactive

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner

/**
 * Whether the app is in the foreground, for the form's deadlines: a deadline counts only foreground
 * time, so a viewer who switches apps or locks the phone mid-load never comes back to a failure.
 * Main thread only.
 */
internal interface LeadFormForeground {
    val isForeground: Boolean

    /** Calls [listener] with `true` on return to the foreground and `false` on leaving it; returns the unsubscribe. */
    fun observe(listener: (Boolean) -> Unit): () -> Unit
}

/** A process that is always in the foreground (tests, and a process whose lifecycle cannot be read). */
internal object AlwaysForeground : LeadFormForeground {
    override val isForeground: Boolean = true

    override fun observe(listener: (Boolean) -> Unit): () -> Unit = {}
}

/**
 * A [Lifecycle] read as foreground (STARTED or more) or background. A lifecycle that has not moved
 * yet (INITIALIZED: for example an app that removed the androidx.startup provider) counts as
 * foreground, so a deadline is never frozen for good; it then also counts background time. A
 * lifecycle that cannot be read at all counts as foreground too.
 */
internal class LifecycleForeground(private val lifecycle: () -> Lifecycle) : LeadFormForeground {
    override val isForeground: Boolean
        get() = try {
            val state = lifecycle().currentState
            state == Lifecycle.State.INITIALIZED || state.isAtLeast(Lifecycle.State.STARTED)
        } catch (_: Throwable) {
            true
        }

    override fun observe(listener: (Boolean) -> Unit): () -> Unit = try {
        val observed = lifecycle()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> listener(true)
                Lifecycle.Event.ON_STOP -> listener(false)
                else -> Unit
            }
        }
        observed.addObserver(observer)
        val unsubscribe: () -> Unit = { observed.removeObserver(observer) }
        unsubscribe
    } catch (_: Throwable) {
        {}
    }
}

/** The app process's own lifecycle (`ProcessLifecycleOwner`): STARTED while any Activity is started. */
internal val ProcessForeground: LeadFormForeground = LifecycleForeground { ProcessLifecycleOwner.get().lifecycle }

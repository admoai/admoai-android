package com.admoai.sdk.interactive

import java.lang.ref.WeakReference

/**
 * The live [LeadFormController]s of one SDK instance: it bounds how many hidden forms are loaded
 * at once and closes every one when the user or the value provider changes. Holds weak references,
 * so it never keeps a form alive. The list is guarded so the app may change the user from any
 * thread; controllers themselves are only touched on the main thread.
 *
 * It also owns the lead-form generation: a counter every user change and opt-out advances
 * synchronously, on the calling thread, before any cleanup is posted. A controller keeps the
 * generation it was created under and stops looking up or sending values once it is stale, so
 * nothing of the old user is released while the cleanup waits for the main thread.
 */
internal class LeadFormRegistry(private val contract: BridgeContract = BridgeContract) {
    private val controllers = ArrayList<WeakReference<LeadFormController>>()

    private var generation = 0L

    /** Advanced by every survey opt-out, so a survey admitted before it never registers after it. */
    private var surveyGeneration = 0L

    /**
     * The survey instances this SDK instance opened (their page answered `activated`). A survey opened
     * once reopens on its session (PC-BR-164): the serve deadline judges only the first open (PC-BR-143).
     * Forgotten when surveys are turned off or every form is disposed, so a reopen never crosses a user.
     */
    private val openedSurveys = HashSet<String>()

    /**
     * The events each opened survey instance already reported, shared by every controller on it: a
     * reopened survey reports a step or an event once per form instance, as a reloaded one does. Kept
     * for opened surveys only, so it grows with what the viewer opened, not with what was served.
     */
    private val surveyEventsFired = HashMap<String, MutableSet<String>>()

    /**
     * Records that [controller]'s survey was opened, only while [controller] is still registered:
     * turning surveys off or disposing every form detaches it first, so nothing is recorded for a survey
     * that was closed that way. Turning Lead Generation off leaves surveys registered. Returns the
     * survey instance's shared set of reported events, or null when nothing was recorded.
     */
    fun markSurveyOpened(controller: LeadFormController): MutableSet<String>? = synchronized(controllers) {
        if (controllers.none { it.get() === controller }) return@synchronized null
        val id = controller.formInstanceId
        openedSurveys += id
        surveyEventsFired.getOrPut(id) { java.util.concurrent.ConcurrentHashMap.newKeySet() }
    }

    /** True when this SDK instance already opened the survey [formInstanceId]. */
    fun wasSurveyOpened(formInstanceId: String): Boolean = synchronized(controllers) { formInstanceId in openedSurveys }

    /** The survey generation a survey admitted now belongs to. */
    fun currentSurveyGeneration(): Long = synchronized(controllers) { surveyGeneration }

    /** The generation a controller created now belongs to. */
    fun currentGeneration(): Long = synchronized(controllers) { generation }

    /** True while [generation] is the current one: no user change or opt-out happened since. */
    fun isCurrent(generation: Long): Boolean = synchronized(controllers) { generation == this.generation }

    /**
     * Runs [block] only while [generation] is current, under the same lock [invalidateAll] takes, so
     * a user change cannot land between the check and what [block] releases. Returns null when stale.
     */
    fun <T> whileCurrent(generation: Long, block: () -> T): T? = synchronized(controllers) {
        if (generation == this.generation) block() else null
    }

    /**
     * Keeps [controller] and returns true only when it was created under the current [generation]
     * and, for a survey, the current [surveyGeneration]; otherwise returns false and keeps nothing:
     * the caller disposes it.
     */
    fun register(controller: LeadFormController, generation: Long, surveyGeneration: Long? = null): Boolean =
        synchronized(controllers) {
            if (generation != this.generation) return@synchronized false
            if (surveyGeneration != null && surveyGeneration != this.surveyGeneration) return@synchronized false
            controllers.removeAll { it.get().let { c -> c == null || c.isDisposed } }
            controllers += WeakReference(controller)
            true
        }

    /** True when [controller] may load now: fewer hidden loaded forms than the contract allows. */
    fun mayPrepare(controller: LeadFormController): Boolean {
        val hidden = live().count { it !== controller && it.countsAsHiddenPrepared }
        return hidden < contract.maxHiddenPreparedForms
    }

    /**
     * Advances the generation and detaches every live controller, in one step under the lock, and
     * returns them for the caller to dispose on the main thread. A controller registered afterwards
     * belongs to the new generation and is not among them.
     */
    fun invalidateAll(): List<LeadFormController> = synchronized(controllers) {
        openedSurveys.clear()
        surveyEventsFired.clear()
        invalidateWhere { true }
    }

    /**
     * As [invalidateAll], but detaches only the controllers [predicate] selects: the generation still
     * advances, so no form created before this call can look up or send values any more.
     */
    fun invalidateWhere(predicate: (LeadFormController) -> Boolean): List<LeadFormController> =
        synchronized(controllers) {
            generation++
            val detached = controllers.mapNotNull { it.get() }.filter(predicate)
            controllers.removeAll { ref -> ref.get().let { it == null || it in detached } }
            detached
        }

    /**
     * A hidden place may have freed: starts the controller that has waited longest to prepare, if
     * any. Called on the main thread by a controller that was shown, ended or disposed.
     */
    fun placeFreed() {
        val next = live().filter { it.isWaitingToPrepare }.minByOrNull { it.waitingSince } ?: return
        next.resumeWaitingPrepare()
    }

    /**
     * Turns surveys off in one step under the lock: advances the survey generation and detaches every
     * live Preference Collector controller, for the caller to dispose on the main thread. A survey
     * admitted before this call can no longer register (see [register]); Lead Generation controllers
     * and their generation are untouched.
     */
    fun detachSurveys(): List<LeadFormController> = synchronized(controllers) {
        surveyGeneration++
        openedSurveys.clear()
        surveyEventsFired.clear()
        val detached = controllers.mapNotNull { it.get() }.filter {
            it.formType ==
                FormExperienceType.PREFERENCE_COLLECTOR
        }
        controllers.removeAll { ref -> ref.get().let { it == null || it in detached } }
        detached
    }

    /** Forgets every controller without disposing them. */
    fun clear() = synchronized(controllers) { controllers.clear() }

    private fun live(): List<LeadFormController> = synchronized(controllers) { controllers.mapNotNull { it.get() } }
}

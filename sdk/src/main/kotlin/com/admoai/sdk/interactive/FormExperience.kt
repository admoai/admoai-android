package com.admoai.sdk.interactive

import com.admoai.sdk.DecisionTiming
import com.admoai.sdk.model.response.InteractiveExperience

/**
 * The kind of form a creative opens, and the experience types an app declares it can show. An open set: a later SDK may know more types, so compare
 * against the constants and always keep an `else` branch; never switch over it exhaustively.
 *
 * @property wireName The type's name in the decision API
 */
@JvmInline
value class FormExperienceType(val wireName: String) {
    override fun toString(): String = wireName

    companion object {
        /** A Lead Generation form: the viewer leaves their contact details. */
        val LEAD_GENERATION = FormExperienceType("lead_generation")

        /** A Preference Collector survey: the viewer answers questions, step by step. */
        val PREFERENCE_COLLECTOR = FormExperienceType("preference_collector")

        /**
         * A Save to Wallet ad. Declared by the app like the types above, but never a form: the ad is
         * an ordinary creative, and the app opens its `destination_url` in the browser.
         */
        val SAVE_TO_WALLET = FormExperienceType("save_to_wallet")
    }
}

/**
 * A form this SDK can open from a creative, whatever its [type]: read it from
 * [com.admoai.sdk.model.response.Creative.formExperience]. One form experience is one form
 * session: two creatives never share one.
 *
 * Its version and expiry are provisional: the form's version is fixed only when the viewer opens it.
 *
 * @property type What kind of form it is
 * @property formId The form this creative opens
 * @property formInstanceId This creative's own form session
 * @property preparedVersionId The version prepared when the ad was chosen
 * @property expiresAtEpochMillis Until when (device clock, milliseconds) the form can first be opened
 */
class FormExperience internal constructor(
    val type: FormExperienceType,
    val formId: String,
    val formInstanceId: String,
    val preparedVersionId: String,
    val expiresAtEpochMillis: Long,
    internal val launchUrl: String,
    internal val preparationToken: String,
    /** The Lead Generation descriptor this view reads from; null for every other type. */
    internal val leadGeneration: InteractiveExperience.LeadGeneration? = null
) {
    @Volatile
    private var ownDeadline: Long? = null

    @Volatile
    private var ownTiming: DecisionTiming? = null

    /**
     * The deadline on the monotonic clock, stamped when the decision response arrived (see
     * [LeadFormDeadlines]). A Lead Generation view shares its descriptor's stamp.
     */
    internal var deadlineElapsedRealtimeMillis: Long?
        get() = leadGeneration?.deadlineElapsedRealtimeMillis ?: ownDeadline
        set(value) {
            if (leadGeneration != null) leadGeneration.deadlineElapsedRealtimeMillis = value else ownDeadline = value
        }

    /** The timing pair of the decision answer that carried this form; the form's events carry it. */
    internal var decisionTiming: DecisionTiming?
        get() = leadGeneration?.decisionTiming ?: ownTiming
        set(value) {
            if (leadGeneration != null) leadGeneration.decisionTiming = value else ownTiming = value
        }

    override fun equals(other: Any?): Boolean = other is FormExperience &&
        type == other.type &&
        formId == other.formId &&
        formInstanceId == other.formInstanceId &&
        preparedVersionId == other.preparedVersionId &&
        expiresAtEpochMillis == other.expiresAtEpochMillis &&
        launchUrl == other.launchUrl &&
        preparationToken == other.preparationToken

    override fun hashCode(): Int {
        var h = type.hashCode()
        h = 31 * h + formId.hashCode()
        h = 31 * h + formInstanceId.hashCode()
        h = 31 * h + preparedVersionId.hashCode()
        h = 31 * h + expiresAtEpochMillis.hashCode()
        h = 31 * h + launchUrl.hashCode()
        h = 31 * h + preparationToken.hashCode()
        return h
    }

    override fun toString(): String = "FormExperience(type=$type, formId=$formId, formInstanceId=$formInstanceId, " +
        "preparedVersionId=$preparedVersionId, expiresAtEpochMillis=$expiresAtEpochMillis, preparationToken=REDACTED)"

    internal companion object {
        /** The general view of a Lead Generation descriptor. */
        fun of(lead: InteractiveExperience.LeadGeneration) = FormExperience(
            type = FormExperienceType.LEAD_GENERATION,
            formId = lead.formId,
            formInstanceId = lead.formInstanceId,
            preparedVersionId = lead.preparedVersionId,
            expiresAtEpochMillis = lead.expiresAtEpochMillis,
            launchUrl = lead.launchUrl,
            preparationToken = lead.preparationToken,
            leadGeneration = lead
        )
    }
}

package com.admoai.sdk.model.response

import com.admoai.sdk.interactive.FormExperience
import com.admoai.sdk.interactive.StandardAttributeKey

/**
 * What a creative opens when tapped, when it is more than a link. Its version and prefill keys are
 * provisional: the form's version is fixed only when the viewer opens it.
 */
sealed class InteractiveExperience {
    /** A Lead Generation form. */
    class LeadGeneration internal constructor(
        val formId: String,
        val formInstanceId: String,
        val preparedVersionId: String,
        val expiresAtEpochMillis: Long,
        val prefillAttributeKeys: List<StandardAttributeKey>,
        internal val launchUrl: String,
        internal val preparationToken: String
    ) : InteractiveExperience() {
        /**
         * The deadline on the monotonic clock (`SystemClock.elapsedRealtime`), stamped when the
         * decision response was received: the time left (by the server's `Date` header, or by the
         * device clock at arrival when there is none) added to the moment of arrival. Null only
         * when no monotonic clock was available; then [expiresAtEpochMillis] is judged against
         * the device clock.
         */
        @Volatile
        internal var deadlineElapsedRealtimeMillis: Long? = null

        /**
         * The timing pair of the decision answer that carried this form; the form's events carry it.
         * Not part of equality, hash or text.
         */
        @Volatile
        internal var decisionTiming: com.admoai.sdk.DecisionTiming? = null

        /** The general view of this form (see [Creative.formExperience]); it shares this deadline and timing. */
        internal val formExperience: FormExperience by lazy { FormExperience.of(this) }

        override fun equals(other: Any?): Boolean = other is LeadGeneration &&
            formId == other.formId &&
            formInstanceId == other.formInstanceId &&
            preparedVersionId == other.preparedVersionId &&
            expiresAtEpochMillis == other.expiresAtEpochMillis &&
            prefillAttributeKeys == other.prefillAttributeKeys &&
            launchUrl == other.launchUrl &&
            preparationToken == other.preparationToken

        override fun hashCode(): Int {
            var h = formId.hashCode()
            h = 31 * h + formInstanceId.hashCode()
            h = 31 * h + preparedVersionId.hashCode()
            h = 31 * h + expiresAtEpochMillis.hashCode()
            h = 31 * h + prefillAttributeKeys.hashCode()
            h = 31 * h + launchUrl.hashCode()
            h = 31 * h + preparationToken.hashCode()
            return h
        }

        override fun toString(): String = "LeadGeneration(formId=$formId, formInstanceId=$formInstanceId, " +
            "preparedVersionId=$preparedVersionId, expiresAtEpochMillis=$expiresAtEpochMillis, " +
            "prefillAttributeKeys=$prefillAttributeKeys, preparationToken=REDACTED)"
    }

    /**
     * The creative needs an experience this type cannot open (an unknown [type], or a descriptor that
     * is malformed). Do not render that creative through this type: a tap would lead nowhere.
     *
     * A Preference Collector survey also reads as `Unsupported("preference_collector")` here, so code
     * written for Lead Generation never meets a case it does not know. Surveys are opened through
     * [Creative.formExperience] once the app called `Admoai.enablePreferenceCollector()`.
     */
    class Unsupported internal constructor(
        val type: String?,
        /** The survey this creative opens, when [type] is a well-formed Preference Collector descriptor. */
        internal val form: FormExperience? = null
    ) : InteractiveExperience() {
        override fun equals(other: Any?): Boolean = other is Unsupported && type == other.type && form == other.form

        override fun hashCode(): Int = 31 * type.hashCode() + form.hashCode()

        override fun toString(): String = "Unsupported(type=$type)"
    }
}

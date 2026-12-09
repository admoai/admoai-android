package com.admoai.sdk.interactive

import com.admoai.sdk.model.request.InteractiveExperienceCapability

/** Turns the app's opt-in state into the declaration a decision request carries. */
internal object InteractiveExperienceOptIn {
    /**
     * The declaration for this request, or null when nothing must be declared: no opt-in, or a
     * device without a secure form surface. A provider that fails declares no key.
     *
     * Lead Generation alone ([provider] set) reads exactly as before Preference Collector: no
     * `supportedTypes`. Once [preferenceCollector] is declared, `supportedTypes` lists exactly the
     * types the app declared, so a survey-only app is never sent a lead form.
     */
    fun requestExtension(
        provider: LeadFormValueProvider?,
        preferenceCollector: Boolean,
        secureSurfaceAvailable: () -> Boolean,
        onProviderFailure: (Throwable) -> Unit
    ): InteractiveExperienceCapability? {
        if (provider == null && !preferenceCollector) return null
        if (!secureSurfaceAvailable()) return null
        val keys = if (provider == null) {
            emptySet()
        } else {
            try {
                provider.availableKeys()
            } catch (t: Throwable) {
                onProviderFailure(t)
                emptySet()
            }
        }
        val types = if (preferenceCollector) {
            listOfNotNull(
                FormExperienceType.LEAD_GENERATION.wireName.takeIf { provider != null },
                FormExperienceType.PREFERENCE_COLLECTOR.wireName
            )
        } else {
            null
        }
        return InteractiveExperienceCapability(
            supported = true,
            availableAttributeKeys = StandardAttributeKey.entries.filter { it in keys }.map { it.wireName },
            supportedTypes = types
        )
    }
}

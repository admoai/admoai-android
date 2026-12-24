package com.admoai.sdk.interactive

import com.admoai.sdk.model.request.InteractiveExperienceCapability

/** Turns the app's opt-in state into the declaration a decision request carries. */
internal object InteractiveExperienceOptIn {
    /**
     * The declaration for this request, or null when nothing must be declared. The forms (Lead
     * Generation and surveys) need a device with a secure form surface; a Save to Wallet ad opens in
     * the browser and does not. A provider that fails declares no key.
     *
     * Lead Generation alone ([provider] set) reads exactly as before Preference Collector: no
     * `supportedTypes`. Once anything else is declared, `supportedTypes` lists exactly the types the
     * app declared, so a survey-only app is never sent a lead form.
     */
    fun requestExtension(
        provider: LeadFormValueProvider?,
        preferenceCollector: Boolean,
        saveToWallet: Boolean,
        secureSurfaceAvailable: () -> Boolean,
        onProviderFailure: (Throwable) -> Unit
    ): InteractiveExperienceCapability? {
        val canHostForms = (provider != null || preferenceCollector) && secureSurfaceAvailable()
        val types = listOfNotNull(
            FormExperienceType.LEAD_GENERATION.takeIf { canHostForms && provider != null },
            FormExperienceType.PREFERENCE_COLLECTOR.takeIf { canHostForms && preferenceCollector },
            FormExperienceType.SAVE_TO_WALLET.takeIf { saveToWallet }
        )
        if (types.isEmpty()) return null
        val keys = if (provider == null || !canHostForms) {
            emptySet()
        } else {
            try {
                provider.availableKeys()
            } catch (t: Throwable) {
                onProviderFailure(t)
                emptySet()
            }
        }
        return InteractiveExperienceCapability(
            supported = true,
            availableAttributeKeys = StandardAttributeKey.entries.filter { it in keys }.map { it.wireName },
            supportedTypes = types.map { it.wireName }.takeIf { types != listOf(FormExperienceType.LEAD_GENERATION) }
        )
    }
}

package com.admoai.sdk.model.request

import kotlinx.serialization.Serializable

/**
 * What a decision request declares this app can show beyond an ordinary ad. Set by the SDK from the app's opt-ins,
 * never by hand: whatever a built request carries here is replaced when it is sent.
 *
 * @property supported Whether this app and device can show any of the declared types
 * @property availableAttributeKeys Names of the standard attributes the app holds for Lead
 *   Generation (keys only, never values); empty when the app did not opt in to Lead Generation
 * @property supportedTypes The types the app declared, by wire name, or null when it declared
 *   Lead Generation only: the request then reads exactly as before Preference Collector
 */
@Serializable
data class InteractiveExperienceCapability(
    val supported: Boolean,
    val availableAttributeKeys: List<String>,
    val supportedTypes: List<String>? = null
) {

    // Binary compatibility: the 2-field constructor and copy that apps compiled before Preference
    // Collector link against must keep existing. HIDDEN keeps them in the bytecode but out of source
    // resolution, so new code always binds to the primary constructor and the generated copy.
    @Deprecated(
        "Binary compatibility with callers compiled before Preference Collector",
        level = DeprecationLevel.HIDDEN
    )
    constructor(supported: Boolean, availableAttributeKeys: List<String>) :
        this(supported, availableAttributeKeys, null)

    @Deprecated(
        "Binary compatibility with callers compiled before Preference Collector",
        level = DeprecationLevel.HIDDEN
    )
    fun copy(
        supported: Boolean = this.supported,
        availableAttributeKeys: List<String> = this.availableAttributeKeys
    ): InteractiveExperienceCapability =
        InteractiveExperienceCapability(supported, availableAttributeKeys, supportedTypes)
}

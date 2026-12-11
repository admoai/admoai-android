package com.admoai.sdk.model.response

/**
 * Who moved a Carousel to the slide now on screen: the second argument of
 * [com.admoai.sdk.Admoai.trackSlideChange].
 *
 * No pager tells you who moved a page, so your app says it: it knows when its own code advanced
 * the Carousel.
 */
enum class SlideChange {
    /**
     * The rider moved the Carousel: a drag or swipe, a tap on an arrow, a tap on a dot. Sent as
     * `slide_swipe`.
     */
    USER,

    /**
     * Your app moved the Carousel on its own, without the rider asking: an auto-play timer. A
     * rider's arrow or dot tap is [USER], even though your code scrolls the pager. Sent as
     * `slide_auto_swipe`.
     */
    AUTOMATIC
}

package com.admoai.sdk.interactive

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The scenarios of `LeadFormForeground.feature`, one test per scenario, on a real `LifecycleRegistry`. */
class LeadFormForegroundTest {
    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }
    private val foreground = LifecycleForeground { owner.registry }

    @Test
    fun `every scenario has a test`() {
        val titles = File("src/main/kotlin/com/admoai/sdk/interactive/LeadFormForeground.feature").readLines()
            .map { it.trim() }
            .filter { it.startsWith("Scenario:") }
            .map { it.substringAfter(":").trim() }
            .toSet()
        val tests = javaClass.declaredMethods.filter {
            it.isAnnotationPresent(Test::class.java)
        }.map { it.name }.toSet()
        assertTrue(titles.isNotEmpty())
        assertEquals(emptySet<String>(), titles - tests)
    }

    @Test
    fun `the app is in the foreground while one of its screens is started`() {
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        assertFalse(foreground.isForeground)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        assertTrue(foreground.isForeground)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        assertTrue(foreground.isForeground)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        assertFalse(foreground.isForeground)
    }

    @Test
    fun `a lifecycle that never moved counts as foreground`() {
        assertEquals(Lifecycle.State.INITIALIZED, owner.registry.currentState)
        assertTrue(foreground.isForeground)
    }

    @Test
    fun `the form hears the app leave and return`() {
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        val heard = mutableListOf<Boolean>()
        val stop = foreground.observe { heard += it }
        heard.clear() // adding an observer replays the events up to the current state
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        assertEquals(listOf(false, true), heard)
        stop()
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        assertEquals(listOf(false, true), heard)
    }

    @Test
    fun `a lifecycle that cannot be read counts as foreground`() {
        val broken = LifecycleForeground { throw IllegalStateException("no process lifecycle") }
        assertTrue(broken.isForeground)
        broken.observe { throw AssertionError("never called") }()
    }
}

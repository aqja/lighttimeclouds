package com.umfluten.lighttimeclouds.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.lang.reflect.Modifier
import java.time.ZoneId

/** One test for both, since they share the one DataStore of the process. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RepositoriesTest {

    private val paris = Place("paris", "Paris", 48.857, 2.352, ZoneId.of("Europe/Paris"))

    @Test
    fun `settings and places are stored as they were, and a place in use stays`() = runBlocking {
        val widgets = WidgetPrefsRepository(RuntimeEnvironment.getApplication())
        val places = PlacesRepository(RuntimeEnvironment.getApplication())
        assertEquals(listOf(Place.DEFAULT), places.all())
        assertFalse("the last place", places.delete(Place.DEFAULT.id))

        val changed = changedSettings(widgetId = 7, place = paris)
        places.save(paris)
        widgets.save(changed)
        assertEquals(changed, widgets.load(7))
        assertEquals(WidgetSettings(widgetId = 8, place = Place.DEFAULT), widgets.load(8))

        assertFalse("used by the widget", places.delete(paris.id))
        widgets.delete(7)
        assertFalse(widgets.isConfigured(7))
        assertTrue(places.delete(paris.id))
        assertEquals(listOf(Place.DEFAULT), places.all())
    }

    /** Else the test above could miss a setting that is not stored. */
    @Test
    fun `the changed settings differ from the defaults in every field`() {
        val changed = changedSettings(widgetId = 7, place = paris)
        val default = WidgetSettings(widgetId = 0)
        for (field in WidgetSettings::class.java.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }) {
            field.isAccessible = true
            assertNotEquals(field.name, field.get(default), field.get(changed))
        }
    }
}

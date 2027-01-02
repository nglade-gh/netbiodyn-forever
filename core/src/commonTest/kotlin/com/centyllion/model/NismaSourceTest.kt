package com.centyllion.model

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Champs NISMA du modèle : absents des fichiers ordinaires, conservés quand ils existent. */
class NismaSourceTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Test
    fun nismaFieldsAreAbsentByDefault() {
        val encoded = json.encodeToString(EntityModel.serializer(), EntityModel(name = "m"))
        assertFalse(encoded.contains("nismaSource"), encoded)
        assertFalse(encoded.contains("nismaOutdated"), encoded)
        val decoded = json.decodeFromString(EntityModel.serializer(), encoded)
        assertNull(decoded.nismaSource)
        assertFalse(decoded.nismaOutdated)
    }

    @Test
    fun nismaSourceSurvivesARoundTrip() {
        val model = EntityModel(
            name = "m",
            entities = listOf(Entity(id = 0, name = "C")),
            nismaSource = "# declare\n- grid 50 50\n",
            nismaOutdated = true,
        )
        val encoded = json.encodeToString(EntityModel.serializer(), model)
        assertTrue(encoded.contains("nismaSource"), encoded)
        assertTrue(encoded.contains("nismaOutdated"), encoded)
        val decoded = json.decodeFromString(EntityModel.serializer(), encoded)
        assertEquals("# declare\n- grid 50 50\n", decoded.nismaSource)
        assertTrue(decoded.nismaOutdated)
    }

    @Test
    fun forSerializationKeepsNismaFields() {
        val model = EntityModel(name = "m", nismaSource = "src", nismaOutdated = false)
        val saved = model.forSerialization()
        assertEquals("src", saved.nismaSource)
    }
}

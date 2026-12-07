package com.rimasbac.roadprint.core.contract

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/**
 * The core contract (docs/adr/0009-shared-feature-architecture.md §3.1): every fixture in android/contract/fixtures
 * (the facade's exact outputs, checked on the Swift side by ContractFixtureTests.swift) decodes strictly into its
 * Kotlin class and encodes back to the same JSON. A field the core adds, renames, retypes or drops fails here.
 */
class ContractFixturesTest {
    /** Fixture name (operations.txt) → the class its operation's result decodes into. */
    private val fixtures: Map<String, KSerializer<*>> = mapOf(
        "open" to serializer<OpenResponse>(),
        "importFile" to serializer<ImportFileResponse>(),
        "recording.none" to serializer<RecordingResponse>(),
        "overview.mi" to serializer<OverviewResponse>(),
        "list.km" to ListSerializer(TripRowDisplay.serializer()),
        "detail.mi" to serializer<TripDetailDisplay>(),
        "shareCard.nightHighway" to serializer<ShareCardDisplay>(),
        "shareCard.roadAtlas" to serializer<ShareCardDisplay>(),
        "shareCard.print" to serializer<ShareCardDisplay>(),
        "myMap.free" to serializer<MyMapDisplay>(),
        "myMap.pro" to serializer<MyMapDisplay>(),
        "myMapCard.pro" to serializer<MyMapCardDisplay>(),
        "yearCard.2026" to serializer<YearCardDisplay>(),
        "printLayout.light" to serializer<PrintLayoutResponse>(),
        "terrainPlan" to serializer<TerrainPlanResponse>(),
        "exportNames" to serializer<ExportNamesResponse>(),
        "importPreview.same" to serializer<ImportPreviewResponse>(),
    )

    private fun resource(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("fixtures/$name")?.use { String(it.readBytes()) }
            ?: error("fixtures/$name is not on the test classpath (android/app/build.gradle.kts adds ../contract)")

    @Test
    fun operationsListMatchesTheCoveredFixtures() {
        val listed = resource("operations.txt").lines().map { it.trim() }.filter { it.isNotEmpty() }
        assertEquals("operations.txt lists an operation twice", listed.size, listed.toSet().size)
        assertEquals("operations.txt and the operations this test covers differ", fixtures.keys.sorted(), listed.sorted())
    }

    @Test
    fun everyFixtureDecodesStrictlyAndRoundTrips() {
        val failures = fixtures.mapNotNull { (name, serializer) ->
            try {
                roundTrip(name, serializer)
            } catch (e: Exception) {
                "$name: ${e.javaClass.simpleName}: ${e.message}"
            }
        }
        if (failures.isNotEmpty()) fail("Contract fixtures that the Kotlin types don't match:\n" + failures.joinToString("\n"))
    }

    @Suppress("UNCHECKED_CAST")
    private fun roundTrip(name: String, serializer: KSerializer<*>): String? {
        val text = resource("$name.json")
        val original = Contract.json.parseToJsonElement(text)
        val decoded = Contract.json.decodeFromString(serializer, text)
        val encoded = Contract.json.encodeToJsonElement(serializer as KSerializer<Any?>, decoded)
        return difference(original, encoded, "$name.json $")?.let { "$name: $it" }
    }

    /**
     * Where `actual` differs from `expected`, or null. Numbers compare by value: Swift writes a whole Double as
     * `1037`, Kotlin as `1037.0`.
     */
    private fun difference(expected: JsonElement, actual: JsonElement, path: String): String? = when {
        expected is JsonObject && actual is JsonObject ->
            if (expected.keys != actual.keys) {
                "$path: keys missing after the round trip ${expected.keys - actual.keys}, added ${actual.keys - expected.keys}"
            } else {
                expected.keys.firstNotNullOfOrNull { difference(expected.getValue(it), actual.getValue(it), "$path.$it") }
            }
        expected is JsonArray && actual is JsonArray ->
            if (expected.size != actual.size) "$path: ${expected.size} items, ${actual.size} after the round trip"
            else expected.indices.firstNotNullOfOrNull { difference(expected[it], actual[it], "$path[$it]") }
        expected is JsonNull || actual is JsonNull ->
            if (expected == actual) null else "$path: $expected, $actual after the round trip"
        expected is JsonPrimitive && actual is JsonPrimitive -> when {
            expected.isString || actual.isString ->
                if (expected == actual) null else "$path: $expected, $actual after the round trip"
            expected.content == actual.content -> null
            expected.content.toDoubleOrNull() != null && expected.content.toDoubleOrNull() == actual.content.toDoubleOrNull() -> null
            else -> "$path: ${expected.content}, ${actual.content} after the round trip"
        }
        else -> "$path: $expected, $actual after the round trip"
    }
}

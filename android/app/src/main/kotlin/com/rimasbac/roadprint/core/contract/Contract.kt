package com.rimasbac.roadprint.core.contract

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer

/**
 * The typed side of the core contract (docs/adr/0009-shared-feature-architecture.md §3.1, §3.2): what the
 * Swift facade (android/core-android) returns, decoded strictly. A field the core adds, renames or drops
 * fails decoding here and in the contract tests (android/contract/fixtures), so both sides change together.
 *
 * Mirroring rules: Swift field names as they are; optional fields nullable with default null; Swift enums
 * with String raw values as Kotlin enums with `@SerialName`; `Date` as epoch milliseconds (Long); `UUID` as String.
 */
object Contract {
    @OptIn(ExperimentalSerializationApi::class)
    val json = Json {
        ignoreUnknownKeys = false
        explicitNulls = false
    }

    fun <T> decode(serializer: KSerializer<T>, bytes: ByteArray): T = json.decodeFromString(serializer, String(bytes))

    inline fun <reified T> decode(bytes: ByteArray): T = decode(serializer<T>(), bytes)
}

/** The raw value the core writes for this enum constant (its `@SerialName`). */
inline fun <reified E : Enum<E>> E.raw(): String = serializer<E>().descriptor.getElementName(ordinal)

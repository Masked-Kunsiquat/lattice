package com.lattice.features.settings.licences

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Where the open-source licence list comes from (#134): the JSON the build writes from the app's own
 * dependencies (the AboutLibraries Gradle plugin, offline, with the licence texts from
 * `app/aboutlibraries/`). Bound by the Android app only; elsewhere the Settings row is hidden.
 */
fun interface LicenceSource {
    suspend fun read(): String
}

/** One bundled library, with its licences in the order the build lists them. */
data class OpenSourceLibrary(
    val id: String,
    val name: String,
    val version: String?,
    val website: String?,
    val licences: List<LicenceText>,
)

/** A licence by name: its full [text] when the app carries it, otherwise only its [url] (terms, not a licence). */
data class LicenceText(val name: String, val url: String?, val text: String?)

@Serializable
private data class Export(val libraries: List<ExportLibrary>, val licenses: Map<String, ExportLicence> = emptyMap())

@Serializable
private data class ExportLibrary(
    val uniqueId: String,
    val name: String,
    val artifactVersion: String? = null,
    val website: String? = null,
    @SerialName("licenses") val licences: List<String> = emptyList(),
)

@Serializable
private data class ExportLicence(val name: String, val url: String? = null, val content: String? = null)

private val json = Json { ignoreUnknownKeys = true }

/** The libraries in [export], sorted by name; a licence id with no entry is shown as the id itself. */
fun parseLicences(export: String): List<OpenSourceLibrary> {
    val data = json.decodeFromString<Export>(export)
    return data.libraries
        .map { lib ->
            OpenSourceLibrary(
                id = lib.uniqueId,
                name = lib.name,
                version = lib.artifactVersion,
                website = lib.website,
                licences = lib.licences.map { id ->
                    data.licenses[id]?.let { LicenceText(it.name, it.url, it.content?.takeIf(String::isNotBlank)) } ?: LicenceText(id, null, null)
                },
            )
        }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}

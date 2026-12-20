package com.voxmotion.core.model

import kotlinx.serialization.json.Json

object ProjectSerializer {
    val json: Json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }

    fun encode(project: DocumentaryProject): String =
        json.encodeToString(DocumentaryProject.serializer(), project)

    fun decode(raw: String): Result<DocumentaryProject> = runCatching {
        val project = json.decodeFromString(DocumentaryProject.serializer(), raw)
        require(project.id.isNotBlank()) { "Project ID is blank" }
        require(project.title.isNotBlank()) { "Project title is blank" }
        // Guarantee all 12 standard tracks exist if older schema omitted any
        val existingTypes = project.tracks.map { it.type }.toSet()
        val missingTracks = TrackType.visualOrder.filterNot { it in existingTypes }.map { type ->
            TimelineTrack(
                id = "trk_${type.name.lowercase()}",
                type = type,
                name = type.displayName,
                zOrder = type.defaultZOrder
            )
        }
        if (missingTracks.isEmpty()) project else project.copy(tracks = project.tracks + missingTracks)
    }
}

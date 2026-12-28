package com.nickesh.streamapp.data

import kotlinx.serialization.Serializable

enum class Kind { MOVIE, SERIES }

@Serializable
data class TitleSummary(
    val tmdbId: Int,
    val kind: Kind,
    val title: String,
    val year: String?,
    val overview: String?,
    val rating: Double?,
    val genres: List<String>,
    val posterUrl: String?,
    val backdropUrl: String?,
)

data class CastMember(val name: String, val character: String?, val photoUrl: String?)

data class TitleDetails(
    val summary: TitleSummary,
    val runtimeMin: Int?,
    val seasonCount: Int?,
    val logoUrl: String?,
    val trailerYoutubeKey: String?,
    val cast: List<CastMember>,
)

data class EpisodeMeta(
    val number: Int,
    val name: String,
    val overview: String?,
    val runtimeMin: Int?,
    val stillUrl: String?,
)

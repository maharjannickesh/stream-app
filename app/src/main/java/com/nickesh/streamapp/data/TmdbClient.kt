package com.nickesh.streamapp.data

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

private const val IMAGE_BASE = "https://image.tmdb.org/t/p/"
private const val POSTER = "${IMAGE_BASE}w342"
private const val BACKDROP = "${IMAGE_BASE}w1280"
private const val STILL = "${IMAGE_BASE}w300"
private const val PROFILE = "${IMAGE_BASE}w185"
private const val LOGO = "${IMAGE_BASE}w500"
private const val MAX_CAST = 12

/** TMDB's standard movie and TV genre ids. */
private val GENRES = mapOf(
    12 to "Adventure",
    14 to "Fantasy",
    16 to "Animation",
    18 to "Drama",
    27 to "Horror",
    28 to "Action",
    35 to "Comedy",
    36 to "History",
    37 to "Western",
    53 to "Thriller",
    80 to "Crime",
    99 to "Documentary",
    878 to "Science Fiction",
    9648 to "Mystery",
    10402 to "Music",
    10749 to "Romance",
    10751 to "Family",
    10752 to "War",
    10759 to "Action & Adventure",
    10762 to "Kids",
    10763 to "News",
    10764 to "Reality",
    10765 to "Sci-Fi & Fantasy",
    10766 to "Soap",
    10767 to "Talk",
    10768 to "War & Politics",
    10770 to "TV Movie",
)

/** One page of a discover or search listing. */
data class TitlePage(val titles: List<TitleSummary>, val page: Int, val totalPages: Int) {
    // TMDB rejects pages past 500, however many it reports.
    val hasMore: Boolean get() = page < minOf(totalPages, 500)
}

class TmdbClient(
    private val http: OkHttpClient,
    private val apiKey: String,
    baseUrl: String = "https://api.themoviedb.org/3/",
) {
    private val base = baseUrl.toHttpUrl()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun trendingToday(): List<TitleSummary> =
        get<PageDto>("trending/all/day").results.mapNotNull { item ->
            when (item.mediaType) {
                "movie" -> item.toSummary(Kind.MOVIE)
                "tv" -> item.toSummary(Kind.SERIES)
                else -> null
            }
        }

    suspend fun trending(kind: Kind): List<TitleSummary> =
        get<PageDto>("trending/${kind.tmdbType}/day").results.map { it.toSummary(kind) }

    suspend fun discover(kind: Kind, genreId: Int, page: Int = 1): TitlePage =
        get<PageDto>(
            "discover/${kind.tmdbType}",
            "with_genres" to genreId.toString(),
            "sort_by" to "popularity.desc",
            "page" to page.toString(),
            "include_adult" to "false",
        ).toTitlePage(kind)

    suspend fun search(kind: Kind, query: String, page: Int = 1): TitlePage =
        get<PageDto>(
            "search/${kind.tmdbType}",
            "query" to query,
            "page" to page.toString(),
            "include_adult" to "false",
        ).toTitlePage(kind)

    suspend fun popular(): List<TitleSummary> = coroutineScope {
        val movies = async { get<PageDto>("movie/popular").results.map { it.toSummary(Kind.MOVIE) } }
        val shows = async { get<PageDto>("tv/popular").results.map { it.toSummary(Kind.SERIES) } }
        interleave(movies.await(), shows.await())
    }

    suspend fun details(tmdbId: Int, kind: Kind): TitleDetails {
        return get<DetailsDto>("${kind.tmdbType}/$tmdbId", "append_to_response" to "credits,videos,images")
            .toDetails(kind)
    }

    suspend fun season(tmdbId: Int, season: Int): List<EpisodeMeta> =
        get<SeasonDto>("tv/$tmdbId/season/$season").episodes.map {
            EpisodeMeta(
                number = it.episodeNumber,
                name = it.name.orEmpty(),
                overview = it.overview.orNull(),
                runtimeMin = it.runtime?.takeIf { minutes -> minutes > 0 },
                stillUrl = image(STILL, it.stillPath),
            )
        }

    private suspend inline fun <reified T> get(
        path: String,
        vararg query: Pair<String, String>,
    ): T = withContext(Dispatchers.IO) {
        val url = base.newBuilder().addPathSegments(path).apply {
            query.forEach { (name, value) -> addQueryParameter(name, value) }
            addQueryParameter("api_key", apiKey)
        }.build()
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            // The message names the path only: the full URL carries the API key.
            if (!response.isSuccessful) throw IOException("TMDB $path failed: HTTP ${response.code}")
            json.decodeFromString<T>(response.body!!.string())
        }
    }
}

private val Kind.tmdbType: String get() = if (this == Kind.MOVIE) "movie" else "tv"

private fun <T> interleave(first: List<T>, second: List<T>): List<T> =
    (0 until maxOf(first.size, second.size)).flatMap {
        listOfNotNull(first.getOrNull(it), second.getOrNull(it))
    }

private fun String?.orNull(): String? = this?.takeIf { it.isNotBlank() }

private fun image(base: String, path: String?): String? = path.orNull()?.let { base + it }

private fun summary(
    tmdbId: Int,
    kind: Kind,
    title: String?,
    date: String?,
    overview: String?,
    rating: Double?,
    genres: List<String>,
    posterPath: String?,
    backdropPath: String?,
) = TitleSummary(
    tmdbId = tmdbId,
    kind = kind,
    title = title.orEmpty(),
    year = date.orNull()?.take(4),
    overview = overview.orNull(),
    // TMDB reports 0.0 for titles nobody has voted on.
    rating = rating?.takeIf { it > 0 },
    genres = genres,
    posterUrl = image(POSTER, posterPath),
    backdropUrl = image(BACKDROP, backdropPath),
)

@Serializable
private data class PageDto(
    val results: List<ItemDto> = emptyList(),
    val page: Int = 1,
    @SerialName("total_pages") val totalPages: Int = 1,
) {
    fun toTitlePage(kind: Kind) = TitlePage(results.map { it.toSummary(kind) }, page, totalPages)
}

/** A list entry. Movies carry `title`/`release_date`, shows `name`/`first_air_date`. */
@Serializable
private data class ItemDto(
    val id: Int,
    @SerialName("media_type") val mediaType: String? = null,
    val title: String? = null,
    val name: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    val overview: String? = null,
    @SerialName("vote_average") val voteAverage: Double? = null,
    @SerialName("genre_ids") val genreIds: List<Int> = emptyList(),
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
) {
    fun toSummary(kind: Kind) = summary(
        id, kind, title ?: name, releaseDate ?: firstAirDate, overview, voteAverage,
        genreIds.mapNotNull(GENRES::get), posterPath, backdropPath,
    )
}

@Serializable
private data class DetailsDto(
    val id: Int,
    val title: String? = null,
    val name: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    val overview: String? = null,
    @SerialName("vote_average") val voteAverage: Double? = null,
    val genres: List<GenreDto> = emptyList(),
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    val runtime: Int? = null,
    @SerialName("episode_run_time") val episodeRunTime: List<Int> = emptyList(),
    @SerialName("number_of_seasons") val numberOfSeasons: Int? = null,
    val credits: CreditsDto = CreditsDto(),
    val videos: VideosDto = VideosDto(),
    val images: ImagesDto = ImagesDto(),
) {
    fun toDetails(kind: Kind) = TitleDetails(
        summary = summary(
            id, kind, title ?: name, releaseDate ?: firstAirDate, overview, voteAverage,
            genres.map { it.name }, posterPath, backdropPath,
        ),
        runtimeMin = (runtime ?: episodeRunTime.firstOrNull())?.takeIf { it > 0 },
        seasonCount = numberOfSeasons,
        logoUrl = image(LOGO, logoPath()),
        trailerYoutubeKey = trailerKey(),
        cast = credits.cast.take(MAX_CAST).map {
            CastMember(it.name, it.character.orNull(), image(PROFILE, it.profilePath))
        },
    )

    /** English first, then a language-neutral logo, then whatever there is. */
    private fun logoPath(): String? = with(images.logos) {
        (firstOrNull { it.language == "en" } ?: firstOrNull { it.language == null } ?: firstOrNull())
            ?.filePath
    }

    private fun trailerKey(): String? {
        val youtube = videos.results.filter { it.site == "YouTube" }
        return (youtube.firstOrNull { it.type == "Trailer" }
            ?: youtube.firstOrNull { it.type == "Teaser" })?.key
    }
}

@Serializable
private data class GenreDto(val name: String)

@Serializable
private data class CreditsDto(val cast: List<CastDto> = emptyList())

@Serializable
private data class CastDto(
    val name: String,
    val character: String? = null,
    @SerialName("profile_path") val profilePath: String? = null,
)

@Serializable
private data class VideosDto(val results: List<VideoDto> = emptyList())

@Serializable
private data class VideoDto(val key: String, val site: String, val type: String)

@Serializable
private data class ImagesDto(val logos: List<LogoDto> = emptyList())

@Serializable
private data class LogoDto(
    @SerialName("file_path") val filePath: String,
    @SerialName("iso_639_1") val language: String? = null,
)

@Serializable
private data class SeasonDto(val episodes: List<EpisodeDto> = emptyList())

@Serializable
private data class EpisodeDto(
    @SerialName("episode_number") val episodeNumber: Int,
    val name: String? = null,
    val overview: String? = null,
    val runtime: Int? = null,
    @SerialName("still_path") val stillPath: String? = null,
)

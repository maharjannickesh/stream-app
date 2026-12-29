package com.nickesh.streamapp.data

import kotlinx.serialization.Serializable

@Serializable
data class LiveCategory(val id: String, val rawName: String)

/**
 * A live channel as the provider lists it. [region] comes from the category's name, which stream
 * rows do not carry, so it is blank until filled from the categories.
 */
@Serializable
data class Channel(
    val streamId: Int,
    val name: String,
    val logoUrl: String?,
    val epgChannelId: String?,
    val categoryId: String,
    val region: String,
    val tvArchive: Boolean,
)

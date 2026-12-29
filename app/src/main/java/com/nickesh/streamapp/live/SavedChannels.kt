package com.nickesh.streamapp.live

import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.SavedChannel

/** What is written down of a channel. A logo [isSecretUrl] would give the provider away is left out. */
internal fun Channel.toSaved(isSecretUrl: (String) -> Boolean) = SavedChannel(
    streamId = streamId,
    name = name,
    logoUrl = logoUrl?.takeUnless(isSecretUrl),
    epgChannelId = epgChannelId,
    region = region,
    categoryId = categoryId,
)

/** A saved channel as a tile and the player take it. Catch-up is not saved, and Live does not use it. */
internal fun SavedChannel.toChannel() = Channel(
    streamId = streamId,
    name = name,
    logoUrl = logoUrl,
    epgChannelId = epgChannelId,
    categoryId = categoryId,
    region = region,
    tvArchive = false,
)

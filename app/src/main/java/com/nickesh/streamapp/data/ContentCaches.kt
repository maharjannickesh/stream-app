package com.nickesh.streamapp.data

import java.io.File

/**
 * Deletes everything cached from the provider and TMDB, so that it is fetched again. Watch progress,
 * favorites and recents are the user's own and are left. Catalogs and caches made before this still
 * read but no longer write; HomeCache has no such guard, so stop whatever writes it first.
 */
fun clearContentCaches(cacheDir: File) {
    File(cacheDir, "home_content.json").delete()
    ProviderCatalog.clear(cacheDir)
    LiveCatalog.clear(cacheDir)
    BrowseCache.clear(cacheDir)
}

/**
 * [clearContentCaches] for another account, whose titles and stream ids would not play. Another
 * server numbers its streams differently, so watch progress goes too; the same one keeps it.
 */
fun clearForAccountChange(cacheDir: File, serverChanged: Boolean) {
    if (serverChanged) File(cacheDir, "resume.json").delete()
    clearContentCaches(cacheDir)
}

package `in`.caffeinelabs.cassettecat.data.library

fun String.matchesFolderFilter(config: FolderFilterConfig): Boolean = when (config.mode) {
    FolderFilterMode.NONE -> true
    FolderFilterMode.WHITELIST -> config.folders.any { isInFolder(it) }
    FolderFilterMode.BLACKLIST -> config.folders.none { isInFolder(it) }
    FolderFilterMode.OFF -> false
}

// Up to a separator, so /Music doesn't take in /Music_Podcasts.
private fun String.isInFolder(folder: String): Boolean = startsWith(folder.trimEnd('/') + "/")

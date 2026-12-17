package `in`.caffeinelabs.cassettecat.ui.util

import androidx.compose.runtime.compositionLocalOf

data class PlayingSong(val id: String? = null, val isPlaying: Boolean = false)

val LocalPlayingSong = compositionLocalOf { PlayingSong() }

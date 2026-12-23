package `in`.caffeinelabs.cassettecat.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.res.stringResource
import `in`.caffeinelabs.cassettecat.R
import `in`.caffeinelabs.cassettecat.data.library.MusicSource

@Composable
fun MusicSource.label(): String = stringResource(
    when (this) {
        MusicSource.Local -> R.string.library_source_local
        MusicSource.Subsonic -> R.string.source_subsonic
        MusicSource.Jellyfin -> R.string.source_jellyfin
        MusicSource.ListeningRoomHost -> R.string.source_room
        MusicSource.Radio -> R.string.source_radio
        MusicSource.Desktop, MusicSource.Computer -> R.string.source_desktop
    }
)

@Composable
fun SourceTag(source: MusicSource, modifier: Modifier = Modifier, overArt: Boolean = false) {
    Text(
        text = source.label(),
        style = if (overArt) {
            MaterialTheme.typography.labelSmall.copy(shadow = Shadow(Color.Black.copy(alpha = 0.8f), Offset(0f, 1f), 4f))
        } else {
            MaterialTheme.typography.labelSmall
        },
        color = if (overArt) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

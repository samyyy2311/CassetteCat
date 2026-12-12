package `in`.caffeinelabs.cassettecat.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.caffeinelabs.cassettecat.BuildConfig
import `in`.caffeinelabs.cassettecat.R
import `in`.caffeinelabs.cassettecat.data.update.ReleaseSection
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick

@Composable
fun WhatsNewSheet(notes: List<ReleaseSection>, onDismiss: () -> Unit) {
    ReleaseSheet(
        title = stringResource(R.string.whats_new_title),
        version = BuildConfig.VERSION_NAME,
        notes = notes,
        onDismiss = onDismiss
    )
}

@Composable
fun UpdateSheet(version: String, notes: List<ReleaseSection>, onDownload: () -> Unit, onDismiss: () -> Unit) {
    ReleaseSheet(
        title = stringResource(R.string.update_prompt_title),
        version = version,
        notes = notes,
        onDismiss = onDismiss
    ) {
        Text(
            stringResource(R.string.update_prompt_message, version),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = hapticClick(onDownload), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.action_download))
        }
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.update_remind_later))
        }
    }
}

/** Offered a few days after install, and again after Later, so new listeners hear about the community. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscordInviteSheet(onJoin: () -> Unit, onDismiss: () -> Unit) {
    // Closed only by its buttons, so a tap beside it or a back press doesn't lose the invite.
    ModalBottomSheet(
        onDismissRequest = {},
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { it != SheetValue.Hidden }),
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp)
        ) {
            Image(painter = painterResource(R.drawable.ic_logo_discord), contentDescription = null, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.discord_invite_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.discord_invite_detail),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = hapticClick(onJoin), modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.discord_invite_join))
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.action_later))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReleaseSheet(
    title: String,
    version: String,
    notes: List<ReleaseSection>,
    onDismiss: () -> Unit,
    actions: (@Composable () -> Unit)? = null
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        // The whole sheet scrolls too, so on a short landscape screen the buttons stay reachable under the notes.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.ic_app_icon),
                    contentDescription = null,
                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
                )
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    Text(
                        stringResource(R.string.whats_new_version, version),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (notes.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                // A long release scrolls within half the screen, so the sheet stays compact and its buttons in reach.
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.45f)
                        .fadingBottomEdge()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp, bottom = 24.dp)
                ) {
                    notes.forEach { section ->
                        section.title?.let { title ->
                            Text(
                                title.uppercase(),
                                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.2.sp),
                                color = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.padding(top = if (section == notes.first()) 0.dp else 12.dp)
                            )
                        }
                        section.notes.forEach { note ->
                            Row {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 8.dp)
                                        .size(4.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.tertiary)
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    note,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            if (actions != null) {
                Spacer(Modifier.height(20.dp))
                actions()
            }
        }
    }
}

private fun Modifier.fadingBottomEdge(): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = 32.dp.toPx().coerceAtMost(size.height)
        drawRect(
            brush = Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - fade, endY = size.height),
            topLeft = Offset(0f, size.height - fade),
            blendMode = BlendMode.DstIn
        )
    }

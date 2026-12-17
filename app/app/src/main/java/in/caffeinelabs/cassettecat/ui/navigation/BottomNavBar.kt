package `in`.caffeinelabs.cassettecat.ui.navigation

import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.settings.NavTab
import `in`.caffeinelabs.cassettecat.ui.util.tapScaleChoice

private data class NavItem(val route: String, val iconRes: Int, val labelRes: Int)

private fun NavTab.item() = when (this) {
    NavTab.HOME -> NavItem(MainRoute.HOME, R.drawable.lucide_ic_house, AppR.string.nav_home)
    NavTab.LIBRARY -> NavItem(MainRoute.LIBRARY, R.drawable.lucide_ic_music, AppR.string.library_title)
    NavTab.RADIO -> NavItem(MainRoute.RADIO, R.drawable.lucide_ic_radio, AppR.string.radio_title)
    NavTab.SEARCH -> NavItem(MainRoute.SEARCH, R.drawable.lucide_ic_search, AppR.string.search_title)
    NavTab.STATS -> NavItem(MainRoute.STATS, R.drawable.lucide_ic_disc_3, AppR.string.nav_listening_record)
    NavTab.SETTINGS -> NavItem(MainRoute.SETTINGS, R.drawable.lucide_ic_settings, AppR.string.settings_title)
}

fun NavTab.route() = item().route

fun parentTabRoute(currentRoute: String?): String? = when {
    currentRoute == MainRoute.HOME || currentRoute?.startsWith("${MainRoute.HOME}/") == true -> MainRoute.HOME
    currentRoute == MainRoute.SEARCH || currentRoute?.startsWith("${MainRoute.SEARCH}/") == true -> MainRoute.SEARCH
    currentRoute == MainRoute.LIBRARY || currentRoute?.startsWith("${MainRoute.LIBRARY}/") == true -> MainRoute.LIBRARY
    currentRoute == MainRoute.RADIO || currentRoute?.startsWith("${MainRoute.RADIO}/") == true -> MainRoute.RADIO
    currentRoute == MainRoute.SETTINGS || currentRoute?.startsWith("${MainRoute.SETTINGS}/") == true -> MainRoute.SETTINGS
    else -> currentRoute
}
@Composable
fun BottomNavBar(
    tabs: List<NavTab>,
    currentRoute: String?,
    contentAlpha: Float = 1f,
    onNavigate: (String) -> Unit,
    onSearchLongPress: () -> Unit = {}
) {
    val activeTabRoute = parentTabRoute(currentRoute)
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        // The side margin gives way on a narrow window, leaving the tabs all the width there is.
        val margin = if (maxWidth - 16.dp >= MIN_TAB_WIDTH * tabs.size) 8.dp else 0.dp
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = margin)
                .alpha(contentAlpha)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.map { it.item() }.forEach { item ->
                NavItemButton(
                    item, activeTabRoute == item.route, contentAlpha > 0.5f, onNavigate, onSearchLongPress,
                    Modifier.weight(1f).fillMaxHeight()
                )
            }
        }
    }
}

private val MIN_TAB_WIDTH = 48.dp

// Wide windows keep the tabs down the side, leaving the height to the page.
@Composable
fun NavRail(
    tabs: List<NavTab>,
    currentRoute: String?,
    contentAlpha: Float = 1f,
    onNavigate: (String) -> Unit,
    onSearchLongPress: () -> Unit = {}
) {
    val activeTabRoute = parentTabRoute(currentRoute)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .alpha(contentAlpha)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
            // A short window can't fit every tab, so the rail scrolls rather than cutting the last ones off.
            .verticalScroll(rememberScrollState())
            .selectableGroup(),
        verticalArrangement = Arrangement.Center
    ) {
        tabs.map { it.item() }.forEach { item ->
            NavItemButton(
                item, activeTabRoute == item.route, contentAlpha > 0.5f, onNavigate, onSearchLongPress,
                Modifier.fillMaxWidth().height(NAV_RAIL_ITEM_HEIGHT)
            )
        }
    }
}

private val NAV_RAIL_ITEM_HEIGHT = 72.dp

@Composable
private fun NavItemButton(
    item: NavItem,
    selected: Boolean,
    interactive: Boolean,
    onNavigate: (String) -> Unit,
    onSearchLongPress: () -> Unit,
    modifier: Modifier
) {
    val tint = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
    val label = stringResource(item.labelRes)
    val onClick = { onNavigate(item.route) }
    val interactionModifier = if (interactive) {
        Modifier.tapScaleChoice(selected, Role.Tab, onSearchLongPress.takeIf { item.route == MainRoute.SEARCH }, onClick)
    } else Modifier
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .then(interactionModifier)
            .padding(vertical = 4.dp)
    ) {
        Icon(
            painter = painterResource(item.iconRes),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            maxLines = 1
        )
    }
}

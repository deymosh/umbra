package com.umbra.app.ui.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.umbra.app.R
import com.umbra.app.ui.theme.UmbraTheme

/**
 * The persistent bottom bar: icon-only tabs on the void background under one hairline. The
 * selected tab gets the filled icon on a faint pill; the Notifications tab carries a corona count
 * badge while something is unread.
 */
@Composable
fun UmbraBottomBar(
    tabs: List<UmbraTab>,
    selected: UmbraTab,
    unreadNotifications: Int,
    onSelect: (UmbraTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.background(MaterialTheme.colorScheme.background)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(56.dp)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                BarItem(
                    tab = tab,
                    selected = tab == selected,
                    badgeCount = if (tab == UmbraTab.Notifications) unreadNotifications else 0,
                    onClick = { onSelect(tab) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun BarItem(
    tab: UmbraTab,
    selected: Boolean,
    badgeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = stringResource(tab.label)
    val description = if (badgeCount > 0) {
        pluralStringResource(R.plurals.tab_unread_count_cd, badgeCount, label, badgeCount)
    } else {
        label
    }
    Box(
        modifier = modifier
            .fillMaxHeight()
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
                interactionSource = null,
                indication = ripple(bounded = false, radius = 28.dp)
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = 56.dp, height = 32.dp)
                .background(
                    if (selected) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f) else Color.Transparent,
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (selected) tab.selectedIcon else tab.icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
            if (badgeCount > 0) {
                CountBadge(
                    count = badgeCount,
                    // Starts at the icon's top-right corner inside the 56×32 pill; "99+" still fits.
                    modifier = Modifier.align(Alignment.TopStart).offset(x = 30.dp, y = 0.dp)
                )
            }
        }
    }
}

/** A corona pill with the unread count, ringed in the bar's background so it lifts off the icon. */
@Composable
private fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .border(2.dp, MaterialTheme.colorScheme.background, CircleShape)
            .padding(2.dp)
            .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
            .clip(CircleShape)
            .background(UmbraTheme.colors.corona)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (count > MAX_BADGE_COUNT) "$MAX_BADGE_COUNT+" else count.toString(),
            color = MaterialTheme.colorScheme.onPrimary,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both)
            ),
            maxLines = 1
        )
    }
}

private const val MAX_BADGE_COUNT = 99

/** The compose action as a lit eclipse: corona-colored disc with a soft outer glow. */
@Composable
fun ComposeFab(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val corona = UmbraTheme.colors.corona
    Box(
        modifier = modifier
            .size(56.dp)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        0.6f to corona.copy(alpha = 0.45f),
                        1f to Color.Transparent,
                        center = center,
                        radius = size.minDimension / 2f + 10.dp.toPx()
                    ),
                    radius = size.minDimension / 2f + 10.dp.toPx()
                )
            }
            .clip(CircleShape)
            .background(corona)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.Edit,
            contentDescription = stringResource(R.string.compose_note_cd),
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(22.dp)
        )
    }
}

package com.messages.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.messages.app.R
import com.messages.designsystem.DockIcons
import kotlin.math.roundToInt

// Report the visible height to Scaffold so the search field, list inset and hit regions
// follow the same spring. Measure at natural height even for large text and role errors.
internal fun Modifier.collapseForSearch(progress: () -> Float, active: Boolean) = clipToBounds()
    .layout { measurable, constraints ->
        val child = measurable.measure(constraints)
        val height = (child.height * (1f - progress())).roundToInt()
        layout(child.width, height) {
            child.placeRelativeWithLayer(0, height - child.height) {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = 1f - progress()
            }
        }
    }
    .then(if (!active) Modifier else Modifier.clearAndSetSemantics {})

internal fun Modifier.paneVisibility(opacity: () -> Float, active: Boolean) = fillMaxSize()
    .zIndex(if (active) 1f else 0f)
    .graphicsLayer {
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = opacity()
        translationX = if (alpha == 0f) size.width * 2f else 0f
    }
    .then(if (active) Modifier else Modifier.clearAndSetSemantics {})

@Composable
internal fun InboxSearchField(
    active: Boolean,
    editable: Boolean,
    progress: () -> Float,
    enabled: Boolean,
    value: String,
    hasChips: Boolean,
    focusRequester: FocusRequester,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    val hint = stringResource(if (hasChips) R.string.home_search_add_keyword else R.string.home_search_placeholder)
    // The shared bar already samples the live list. A second blur here would sample
    // the same pixels twice and waste a render pass.
    val isDark = com.messages.designsystem.LocalDarkTheme.current
    Box(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth().heightIn(min = 48.dp).clip(CircleShape)
            .background(colors.surface)
            .then(
                if (active) {
                    Modifier.border(
                        width = if (isDark) 3.dp else 1.5.dp,
                        color = if (isDark) colors.onSurface else com.messages.designsystem.DesignTokens.Light.FocusAccent,
                        shape = CircleShape,
                    )
                } else Modifier,
            )
            .testTag("home_search_pill"),
    ) {
        Row(
            Modifier.fillMaxWidth().then(if (active) Modifier else Modifier.clearAndSetSemantics {}),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose, enabled = active) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(DockIcons.Search, null, Modifier.size(20.dp).graphicsLayer {
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        alpha = 1f - progress()
                    }, colors.onSurface)
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        if (active) stringResource(R.string.chat_close_search) else null,
                        Modifier.graphicsLayer {
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                            alpha = progress()
                        },
                        colors.onSurface,
                    )
                }
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = editable,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.onSurface),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                modifier = Modifier.weight(1f).focusRequester(focusRequester).padding(vertical = 10.dp),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(hint, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        inner()
                    }
                },
            )
            if (value.isNotEmpty() || hasChips) {
                IconButton(onClick = onClear, enabled = active) {
                    Icon(Icons.Filled.Close, stringResource(R.string.action_clear), tint = colors.onSurface)
                }
            } else {
                Spacer(Modifier.width(16.dp))
            }
        }
        if (!active) {
            Box(Modifier.matchParentSize().clickable(enabled = enabled, role = Role.Button, onClickLabel = hint, onClick = onOpen)
                .semantics { contentDescription = hint })
        }
    }
}

@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.example.studyflow

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Button as MaterialButton
import androidx.compose.material3.TextButton as MaterialTextButton
import androidx.compose.material3.OutlinedButton as MaterialOutlinedButton
import androidx.compose.material3.FilledTonalButton as MaterialTonalButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal data class VisualPolicy(val reduceMotion: Boolean)
internal val LocalVisualPolicy = staticCompositionLocalOf<VisualPolicy?> { null }

@Composable private fun Modifier.pressFeedback(interactions: MutableInteractionSource): Modifier {
    val policy = LocalVisualPolicy.current ?: systemVisualPolicy()
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (pressed && !policy.reduceMotion) .965f else 1f,
        animationSpec = spring(stiffness = 700f, dampingRatio = .72f), label = "button-press")
    return graphicsLayer { scaleX = scale; scaleY = scale }.then(
        if (focused) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(50)) else Modifier
    )
}

@Composable internal fun StudyButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    MaterialButton(onClick = onClick, modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).pressFeedback(interactions), enabled = enabled, interactionSource = interactions, content = content)
}
@Composable internal fun StudyTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    MaterialTextButton(onClick = onClick, modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).pressFeedback(interactions), enabled = enabled, interactionSource = interactions, content = content)
}
@Composable internal fun StudyOutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    MaterialOutlinedButton(onClick = onClick, modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).pressFeedback(interactions), enabled = enabled, interactionSource = interactions, content = content)
}
@Composable internal fun StudyTonalButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    MaterialTonalButton(onClick = onClick, modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).pressFeedback(interactions), enabled = enabled, interactionSource = interactions, content = content)
}

@Composable private fun systemVisualPolicy(): VisualPolicy {
    val context = LocalContext.current
    fun reduced(): Boolean = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f ||
        Settings.Global.getFloat(context.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f) == 0f
    var reduce by remember { mutableStateOf(reduced()) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(selfChange: Boolean) { reduce = reduced() } }
        val resolver = context.contentResolver
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.TRANSITION_ANIMATION_SCALE), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return VisualPolicy(reduce)
}

@Composable internal fun StudyBackdropScene(content: @Composable () -> Unit) {
    val policy = LocalVisualPolicy.current ?: systemVisualPolicy()
    val base = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(base,
        lerp(base, MaterialTheme.colorScheme.secondaryContainer, .48f), base)))) {
        CompositionLocalProvider(LocalVisualPolicy provides policy,
            LocalContentColor provides MaterialTheme.colorScheme.onBackground) { content() }
    }
}

/** Mist-white cards; featured surfaces use the reference design's soft lavender. */
@Composable internal fun StudyInfoCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    featured: Boolean = false,
    containerColor: Color = Color.Unspecified,
    content: @Composable ColumnScope.() -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val surface = if (containerColor != Color.Unspecified) containerColor else if (featured)
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = .92f)
        else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = .94f)
    val primary = MaterialTheme.colorScheme.primary
    val border = MaterialTheme.colorScheme.outlineVariant
    val reduceMotion = LocalVisualPolicy.current?.reduceMotion ?: false
    val shape = RoundedCornerShape(24.dp)
    val scale by animateFloatAsState(if (onClick != null && pressed && !reduceMotion) .985f else 1f,
        animationSpec = spring(stiffness = 700f, dampingRatio = .72f), label = "card-press")
    var cardModifier = modifier.heightIn(min = 48.dp)
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .shadow(8.dp, shape, ambientColor = primary.copy(alpha = .10f), spotColor = primary.copy(alpha = .10f))
        .clip(shape).background(surface)
        .border(if (focused) 2.dp else 1.dp, if (focused) primary else border.copy(alpha = .45f), shape)
    if (onClick != null) cardModifier = cardModifier.clickable(interactionSource = interactions, indication = LocalIndication.current,
        role = Role.Button, onClick = onClick)
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
    Column(cardModifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

/** Row-major order is identical on phones; only the first item spans both wide-screen columns. */
@Composable internal fun <T> BentoGrid(
    items: List<T>, modifier: Modifier = Modifier, key: (T) -> Any,
    content: @Composable (T, Boolean, Modifier) -> Unit
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val wide = maxWidth >= 600.dp
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items.firstOrNull()?.let { item -> key(key(item)) { content(item, true, Modifier.fillMaxWidth()) } }
            val rows = if (wide) items.drop(1).chunked(2) else items.drop(1).map { listOf(it) }
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { item -> key(key(item)) { Box(Modifier.weight(1f)) { content(item, false, Modifier.fillMaxWidth()) } } }
                    if (wide && row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

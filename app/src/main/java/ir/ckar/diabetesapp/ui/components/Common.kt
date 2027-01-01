package ir.ckar.diabetesapp.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.ui.cardBodyDisplayFa
import ir.ckar.diabetesapp.ui.cardSummaryFa
import ir.ckar.diabetesapp.ui.isLongCardText
import ir.ckar.diabetesapp.ui.normalizeDigits

/** Unique scroll identity of the current destination, provided by
 * the app shell. AnimatedContent composes the outgoing and incoming
 * pages together, so a shared rememberSaveable key crashes with
 * "Key page was used multiple times" (test33 review U33-02). */
val LocalPageScrollKey = compositionLocalOf { "page" }

@Composable
fun ProvidePageScrollKey(key: String, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPageScrollKey provides key) { content() }
}

/**
 * Scrollable page with an optional sticky action bar pinned to the
 * bottom (above the navigation bar). Content always scrolls, so no
 * card — however long, however large the system font — can push the
 * main buttons off the screen or trap them half-visible.
 */
@Composable
fun Page(
    bottomBar: (@Composable () -> Unit)? = null,
    // Stable identity for this screen's scroll position. Without a
    // key, screens composed in the same slot share one saved scroll
    // state and a quantity change / return navigation can restore
    // another screen's offset (page appears to jump).
    scrollKey: String? = null,
    // True only outside the app Scaffold (widget config), where no
    // Scaffold padding already lifts content above the navigation bar.
    consumeNavigationBarInsets: Boolean = false,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier.fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.25f),
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.background,
                    )
                )
            )
            .then(
            if (consumeNavigationBarInsets) Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
            else Modifier
        )
    ) {
        Column(
            modifier = Modifier
                .weight(1f)

                .fillMaxWidth()
                .verticalScroll(androidx.compose.runtime.saveable.rememberSaveable(key = scrollKey ?: LocalPageScrollKey.current, saver = androidx.compose.foundation.ScrollState.Saver) { androidx.compose.foundation.ScrollState(0) })
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) { content() }
        if (bottomBar != null) {
            // adjustResize already shrinks the activity window above
            // the keyboard. Adding IME padding here counted the
            // keyboard twice: content stuck to the top and a keyboard-
            // sized blank area remained under the buttons. Only the navigation bar is
            // padded, and only outside the app Scaffold.
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                shadowElevation = 8.dp,
modifier = Modifier,
            ) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) { bottomBar() }
                }
            }
        }
    }
}

/**
 * test50 gentle card entrance: fade + small rise, staggered by
 * [index] so the home page settles top-to-bottom instead of popping
 * in all at once. Honors the system reduce-motion setting (the same
 * LocalReduceMotion the page transitions use): then content is
 * simply there, no movement at all. Purely visual — content is
 * composed and clickable from the first frame.
 */
// Process-level: the staggered entrance plays once per app run.
// Leaving Home disposes its composition; without this, every return
// would replay the whole fade/slide in front of the mother.
private var entrancePlayedOnce = false

@Composable
fun Entrance(index: Int = 0, content: @Composable () -> Unit) {
    val reduceMotion = ir.ckar.diabetesapp.ui.theme.LocalReduceMotion.current
    var shown by remember { mutableStateOf(reduceMotion || entrancePlayedOnce) }
    LaunchedEffect(Unit) { shown = true; entrancePlayedOnce = true }
    val risePx = with(androidx.compose.ui.platform.LocalDensity.current) {
        28.dp.toPx()
    }
    val progress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = if (reduceMotion) 0 else 320,
            delayMillis = if (reduceMotion) 0 else (index.coerceIn(0, 6) * 60),
            easing = androidx.compose.animation.core.FastOutSlowInEasing,
        ),
        label = "entrance",
    )
    Box(
        Modifier.fillMaxWidth().graphicsLayer {
            // Alpha floor: content is never fully invisible while
            // it is already composed, tappable and in semantics.
            alpha = 0.15f + 0.85f * progress
            translationY = (1f - progress) * risePx
        },
    ) { content() }
}

/* test61 semantic card colors, fixed meaning in every theme/accent:
 * DANGER deep red = critical, act now / do not inject;
 * WARN red = warning, check/acknowledge before acting;
 * ACCENT blue-teal = information (update, doctor consultation);
 * PLAIN violet = note/tip;
 * GOOD green = safe/completed.
 * Meaning is never color alone: icon + explicit title carry it too. */
enum class Tone { PLAIN, ACCENT, GOOD, WARN, DANGER }

data class TonePalette(
    val container: Color, val content: Color,
    val border: Color, val iconContainer: Color,
)

fun tonePalette(tone: Tone, dark: Boolean): TonePalette = when (tone) {
    Tone.DANGER -> if (dark) TonePalette(
        Color(0xFF5C1410), Color(0xFFFFDAD4),
        Color(0xFFFF8A7A), Color(0xFF7A1F18),
    ) else TonePalette(
        Color(0xFFF9DEDC), Color(0xFF410E0B),
        Color(0xFFB3261E), Color(0xFFF2B8B5),
    )
    Tone.WARN -> if (dark) TonePalette(
        Color(0xFF4A1712), Color(0xFFFFD9D2),
        Color(0xFFE5735F), Color(0xFF66231B),
    ) else TonePalette(
        Color(0xFFFDECEA), Color(0xFF5F1410),
        Color(0xFFC62828), Color(0xFFF8CFCB),
    )
    Tone.ACCENT -> if (dark) TonePalette(
        Color(0xFF0E3A45), Color(0xFFCDEFF7),
        Color(0xFF5FC6D8), Color(0xFF175263),
    ) else TonePalette(
        Color(0xFFDDF2F7), Color(0xFF073B47),
        Color(0xFF147A8A), Color(0xFFBFE6EF),
    )
    Tone.PLAIN -> if (dark) TonePalette(
        Color(0xFF33254D), Color(0xFFE9DEFF),
        Color(0xFFB79CED), Color(0xFF463366),
    ) else TonePalette(
        Color(0xFFEEE7FA), Color(0xFF35205E),
        Color(0xFF7E57C2), Color(0xFFDCCFF5),
    )
    Tone.GOOD -> if (dark) TonePalette(
        Color(0xFF123D27), Color(0xFFC9F2D8),
        Color(0xFF63C98A), Color(0xFF1D5738),
    ) else TonePalette(
        Color(0xFFDDF2E3), Color(0xFF0B3D22),
        Color(0xFF1B7A4D), Color(0xFFBFE6CC),
    )
}

private fun toneIcon(tone: Tone): Int = when (tone) {
    Tone.DANGER, Tone.WARN -> R.drawable.ic_warning
    Tone.GOOD -> R.drawable.ic_check_circle
    Tone.ACCENT, Tone.PLAIN -> R.drawable.ic_info
}

/**
 * Information / warning card. Short text shows in full. Long text
 * becomes an accordion: title + short summary + a clear
 * «بیشتر بخوان» control; tapping opens the full text and the control
 * becomes «بستن». The whole header is the tap target (min 56dp) and
 * TalkBack announces expanded/collapsed. Pass [summaryFa] for a
 * hand-written one-line summary and [alwaysExpanded] only for an
 * immediate safety instruction that must never be hidden.
 */
@Composable
fun InfoCard(
    textFa: String,
    tone: Tone = Tone.PLAIN,
    titleFa: String? = null,
    summaryFa: String? = null,
    alwaysExpanded: Boolean = false,
) {
    val dark = MaterialTheme.colorScheme.background.let {
        (0.299 * it.red + 0.587 * it.green + 0.114 * it.blue) < 0.5
    }
    val palette = tonePalette(tone, dark)
    val colors = CardDefaults.cardColors(
        containerColor = palette.container,
        contentColor = palette.content,
    )
    val expandable = !alwaysExpanded && isLongCardText(textFa)
    var expanded by rememberSaveable(titleFa, textFa) { mutableStateOf(false) }
    val summary = remember(textFa, summaryFa) { cardSummaryFa(textFa, summaryFa) }
    val heading = titleFa ?: summary

    Card(
        modifier = Modifier.fillMaxWidth().animateContentSize(),
        colors = colors,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(
            if (tone == Tone.DANGER || tone == Tone.WARN) 2.dp else 1.dp,
            palette.border,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (expandable) 48.dp else 0.dp)
                    .then(
                        if (expandable) Modifier
                            .clickable(role = Role.Button) { expanded = !expanded }
                            .semantics {
                                contentDescription =
                                    if (expanded) "بستن توضیح: $heading" else "باز کردن توضیح: $heading"
                                stateDescription = if (expanded) "باز است" else "بسته است"
                            }
                        else Modifier
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .background(palette.iconContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(toneIcon(tone)),
                        contentDescription = null,
                        tint = palette.content,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    heading,
                    style = if (titleFa != null) MaterialTheme.typography.titleMedium
                    else MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                if (expandable) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (expanded) "بستن" else "بیشتر بخوان",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(
                        painterResource(
                            if (expanded) R.drawable.ic_chevron_up
                            else R.drawable.ic_chevron_down
                        ),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            if (titleFa != null && expandable && !expanded) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
            /* test67: one body rule (cardBodyDisplayFa) — the
               summary is never repeated and never silently eaten. */
            val bodyFa = cardBodyDisplayFa(
                textFa, titleFa, summary, expandable, expanded,
                alwaysExpanded,
            )
            AnimatedVisibility(visible = bodyFa.isNotBlank() && (alwaysExpanded || expanded || (titleFa != null && !expandable)), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                Text(
                    bodyFa,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        }
    }
}

/** The one primary action of a screen. Icon + clear Persian label. */
@Composable
fun BigButton(
    labelFa: String,
    enabled: Boolean = true,
    loading: Boolean = false,
    danger: Boolean = false,
    @DrawableRes iconRes: Int? = null,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed && enabled) 0.97f else 1f, label = "pressScale")
    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        shape = RoundedCornerShape(20.dp),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp, pressedElevation = 1.dp),
        modifier = modifier.heightIn(min = 60.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale },
        colors = if (danger) ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
        ) else ButtonDefaults.buttonColors(),
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
            Spacer(Modifier.width(8.dp))
        } else if (iconRes != null) {
            Icon(painterResource(iconRes), contentDescription = null, Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            labelFa, style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center, maxLines = 2,
            softWrap = true,
        )
    }
}

@Composable
fun SecondaryButton(
    labelFa: String,
    enabled: Boolean = true,
    @DrawableRes iconRes: Int? = null,
    modifier: Modifier = Modifier.fillMaxWidth(),
    minHeight: androidx.compose.ui.unit.Dp = 56.dp,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed && enabled) 0.97f else 1f, label = "pressScale")
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        ),
        modifier = modifier.heightIn(min = minHeight)
            .graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        if (iconRes != null) {
            Icon(painterResource(iconRes), contentDescription = null, Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            labelFa, style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center, maxLines = 2,
            softWrap = true,
        )
    }
}

/** Big numeric entry. Accepts Persian/Arabic digits, reports ASCII digits. */
@Composable
fun BigNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    labelFa: String,
    helperFa: String? = null,
    errorFa: String? = null,
    decimal: Boolean = false,
    autoFocus: Boolean = false,
    password: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    OutlinedTextField(
        value = value,
        onValueChange = { raw ->
            /* test48: never silently drop a separator — pasting
               70.0 into an integer field used to become 700. */
            ir.ckar.diabetesapp.ui.sanitizeNumberInput(raw, decimal)
                ?.let { onValueChange(it) }
        },
        label = { Text(labelFa, style = MaterialTheme.typography.bodyLarge) },
        supportingText = {
            when {
                errorFa != null -> Text(errorFa, color = MaterialTheme.colorScheme.error)
                helperFa != null -> Text(helperFa)
            }
        },
        isError = errorFa != null,
        singleLine = true,
        textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center),
        keyboardOptions = KeyboardOptions(
            keyboardType = when {
                password -> KeyboardType.NumberPassword
                decimal -> KeyboardType.Decimal
                else -> KeyboardType.Number
            }
        ),
        visualTransformation = if (password) {
            PasswordVisualTransformation()
        } else VisualTransformation.None,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier.fillMaxWidth().heightIn(min = 72.dp)
            .then(
                if (autoFocus) {
                    Modifier.focusRequester(focusRequester)
                } else Modifier
            ),
    )
    if (autoFocus) {
        LaunchedEffect(Unit) {
            runCatching { focusRequester.requestFocus() }
        }
    }
}

@Composable
fun ScreenTitle(titleFa: String, subtitleFa: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier.size(width = 44.dp, height = 5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.primary)
        )
        Text(titleFa, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        if (subtitleFa != null) {
            Text(
                subtitleFa,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Collapsed-by-default «today» accordion: one tap opens the list. */
@Composable
fun TodayAccordion(titleFa: String, linesFa: List<String>, warningFa: String? = null) {
    var expanded by rememberSaveable(titleFa) { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .semantics {
                        contentDescription =
                            if (expanded) "بستن $titleFa" else "باز کردن $titleFa"
                        stateDescription = if (expanded) "باز است" else "بسته است"
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "$titleFa (${ir.ckar.diabetesapp.domain.faNum(linesFa.size.toDouble())})",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                Text(
                    if (expanded) "بستن" else "بیشتر بخوان",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Icon(
                    painterResource(
                        if (expanded) R.drawable.ic_chevron_up
                        else R.drawable.ic_chevron_down
                    ),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp),
                )
            }
            AnimatedVisibility(visible = expanded, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (linesFa.isEmpty()) {
                        Text("امروز هنوز چیزی ثبت نشده.",
                            style = MaterialTheme.typography.bodyLarge)
                    } else linesFa.forEach {
                        Text(it, style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth())
                    }
                    warningFa?.let {
                        Text(it, style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (!expanded && warningFa != null) {
                Text(warningFa, style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

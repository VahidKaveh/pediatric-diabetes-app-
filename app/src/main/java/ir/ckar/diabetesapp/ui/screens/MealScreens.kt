package ir.ckar.diabetesapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.domain.confirmInjectGate
import ir.ckar.diabetesapp.domain.parseDecimalInput
import ir.ckar.diabetesapp.ui.DoseDecisionUi
import ir.ckar.diabetesapp.ui.FoodUiItem
import ir.ckar.diabetesapp.ui.GlucoseNeedUi
import ir.ckar.diabetesapp.ui.MealKind
import ir.ckar.diabetesapp.ui.MealUiState
import ir.ckar.diabetesapp.ui.LearningSuggestionUi
import ir.ckar.diabetesapp.ui.components.BigButton
import ir.ckar.diabetesapp.ui.components.BigNumberField
import ir.ckar.diabetesapp.ui.components.EntryTimeSelector
import ir.ckar.diabetesapp.ui.components.InfoCard
import ir.ckar.diabetesapp.ui.components.Page
import ir.ckar.diabetesapp.ui.components.ScreenTitle
import ir.ckar.diabetesapp.ui.components.SecondaryButton
import ir.ckar.diabetesapp.ui.components.Tone
import ir.ckar.diabetesapp.ui.components.TodayAccordion
import ir.ckar.diabetesapp.ui.faNumber
import ir.ckar.diabetesapp.ui.theme.DiabetesTheme

/**
 * Step 1 — food first. The mother picks the food before any glucose
 * question, so the app (not her) decides whether a fresh test is
 * needed. Unknown carbohydrate is labelled, never shown as zero.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun MealFoodScreen(
    state: MealUiState,
    onSearch: (String) -> Unit,
    onCategory: (String?) -> Unit,
    onQuantityChange: (foodId: String, quantity: Double) -> Unit,
    onContinue: () -> Unit,
    onBack: () -> Unit,
    onAddCustomFood: (String, String, String, String, Boolean, Boolean) -> Unit =
        { _, _, _, _, _, _ -> },
    onContextChange: (Boolean, Boolean) -> Unit = { _, _ -> },
    onShowMore: () -> Unit = {},
    onSelectMeal: (MealKind) -> Unit = {},
    onManualTimeChanged: (String?) -> Unit = {},
    onPickFrequentFood: (String) -> Unit = {},
) {
    var showCustom by remember { mutableStateOf(false) }
    var customName by remember { mutableStateOf("") }
    var customCarbs by remember { mutableStateOf("") }
    var customAmount by remember { mutableStateOf("") }
    var customEaten by remember { mutableStateOf("") }
    var zeroConfirmed by remember { mutableStateOf(false) }
    var recipeMode by remember { mutableStateOf(false) }
    Page(
        scrollKey = "meal-food",
        bottomBar = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BigButton(
                    "ادامه", enabled = state.canContinue,
                    iconRes = R.drawable.ic_food,
                    modifier = Modifier.weight(1.6f),
                ) { onContinue() }
                SecondaryButton(
                    "برگرد", iconRes = R.drawable.ic_back,
                    modifier = Modifier.weight(1f),
                ) { onBack() }
            }
        },
    ) {
        ScreenTitle(
            if (state.meal == MealKind.SNACK) "میان‌وعده چه می‌خورد؟" else "${state.meal.labelFa} چه می‌خورد؟",
            "اول نوع وعده و خوراکی را انتخاب کن.",
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MealKind.entries.forEach { kind ->
                FilterChip(
                    selected = state.meal == kind,
                    onClick = { onSelectMeal(kind) },
                    label = { Text(kind.labelFa, style = MaterialTheme.typography.labelLarge) },
                    modifier = Modifier.heightIn(min = 52.dp),
                )
            }
        }
        EntryTimeSelector(
            defaultLabelFa = "الان",
            manualTimeHhMm = state.manualTimeHhMm,
            initialPickerHhMm = state.nowTimeHhMm,
            pickerTitleFa = if (state.meal == MealKind.SNACK) "ساعت واقعی میان‌وعده" else "ساعت واقعی ${state.meal.labelFa}",
            onTimeChanged = onManualTimeChanged,
        )
        AnimatedVisibility(visible = state.queryFa.isBlank() || state.guidance?.isLowSafety == true, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        state.guidance?.let { g ->
            Card(
                modifier = Modifier.fillMaxWidth().testTag("meal_guidance_card"),
                colors = androidx.compose.material3.CardDefaults.cardColors(
                    containerColor = if (g.isLowSafety) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                ),
            ) {
                Column(
                    Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        g.titleFa,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (g.isLowSafety) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        g.messageFa,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (g.isLowSafety) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        g.suggestionFa,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (g.isLowSafety) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
        }
        AnimatedVisibility(visible = state.queryFa.isBlank(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            TodayAccordion("غذاهای امروز", state.todayFoodsFa)
        }
        /* test51: frequent foods for this meal (max 3 chips).
           A tap only finds the food; the amount is never set
           automatically — she still picks the quantity. */
        AnimatedVisibility(visible = state.queryFa.isBlank() && state.frequentChips.isNotEmpty(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "خوراکی‌های همیشگی این وعده",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.frequentChips.forEach { chip ->
                        FilterChip(
                            selected = false,
                            onClick = { onPickFrequentFood(chip.foodId) },
                            label = {
                                Text(
                                    chip.nameFa,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            },
                            modifier = Modifier.heightIn(min = 52.dp)
                                .testTag("frequent_food_chip"),
                        )
                    }
                }
            }
        }
        OutlinedTextField(
            value = state.queryFa,
            onValueChange = onSearch,
            label = { Text("جست‌وجوی خوراکی") },
            placeholder = { Text("مثلاً برنج یا نان") },
            singleLine = true,
            shape = RoundedCornerShape(20.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            trailingIcon = if (state.queryFa.isNotBlank()) {
                { TextButton(onClick = { onSearch("") }) { Text("پاک کن") } }
            } else null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        )
        if (state.categoriesFa.isNotEmpty()) {
            // One horizontally scrollable chip row (Material 3):
            // categories stay one line high so search results are
            // visible immediately, without scrolling past chip rows.
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    FilterChip(
                        selected = state.selectedCategoryFa == null,
                        onClick = { onCategory(null) },
                        label = { Text("همه") },
                        modifier = Modifier.heightIn(min = 52.dp),
                    )
                }
                items(state.categoriesFa) { category ->
                    FilterChip(
                        selected = state.selectedCategoryFa == category,
                        onClick = { onCategory(category) },
                        label = { Text(category) },
                        modifier = Modifier.heightIn(min = 52.dp),
                    )
                }
            }
        }
        state.errorFa?.let { InfoCard(it, Tone.DANGER) }
        if (state.foods.isEmpty()) {
            InfoCard(
                if (state.queryFa.isNotBlank()) {
                    "خوراکی پیدا نشد. «پاک کن» را بزن یا اسمش را ساده‌تر بنویس."
                } else {
                    "در این دسته هنوز خوراکی نیست."
                },
                Tone.ACCENT,
            )
        }
        state.foodCountLabelFa?.let {
            Text(
                it, style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.foods.forEach { food ->
            key(food.id) { FoodRow(food, onQuantityChange) }
        }
        if (state.hasMoreFoods) {
            SecondaryButton(
                state.moreFoodsLabelFa ?: "نمایش بیشتر",
                iconRes = R.drawable.ic_chevron_down,
            ) { onShowMore() }
        }
        // Summary BELOW the list (test33): inserting it above the
        // foods on first selection pushed everything down and the
        // page appeared to jump; below, it shifts nothing visible.
        state.selectedSummaryFa?.let {
            InfoCard(it, Tone.ACCENT, titleFa = "انتخاب تو و جمع کربوهیدرات",
                alwaysExpanded = true)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = state.illness,
                onCheckedChange = { onContextChange(it, state.activity) })
            Text("بیمار است، تب دارد یا سرماخورده است")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = state.activity,
                onCheckedChange = { onContextChange(state.illness, it) })
            Text("بازی یا فعالیت داشته")
        }
        if (!showCustom) {
            SecondaryButton("خوراکی در فهرست نیست؛ از روی بسته اضافه کن") {
                showCustom = true
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !recipeMode,
                    onClick = { recipeMode = false },
                    label = { Text("از روی بسته") },
                    modifier = Modifier.heightIn(min = 52.dp))
                FilterChip(selected = recipeMode,
                    onClick = { recipeMode = true },
                    label = { Text("غذای خانگی") },
                    modifier = Modifier.heightIn(min = 52.dp))
            }
            InfoCard(
                if (recipeMode)
                    "کربوهیدرات همه مواد را جمع کن، وزن غذای پخته‌شده را بنویس و مقدار خوردن را مشخص کن."
                else
                    "فقط «کربوهیدرات کل» روی بسته مهم است، نه فقط قند. " +
                    "اگر کربوهیدرات کل نوشته نشده، صفر حساب نمی‌شود.",
                Tone.WARN,
                titleFa = if (recipeMode) "غذای خانگی ترکیبی" else "خوراکی تازه از روی بسته",
            )
            OutlinedTextField(
                value = customName, onValueChange = { customName = it },
                label = { Text("اسم خوراکی") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            )
            BigNumberField(customCarbs, { customCarbs = it },
                if (recipeMode) "کربوهیدرات همه مواد غذا (گرم)" else "کربوهیدرات کل روی بسته (گرم)", decimal = true)
            BigNumberField(customAmount, { customAmount = it },
                if (recipeMode) "وزن کل غذای پخته‌شده (گرم)" else "این عدد برای چند گرم است؟", decimal = true)
            BigNumberField(customEaten, { customEaten = it },
                "چند گرم می‌خورد؟", decimal = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = zeroConfirmed,
                    onCheckedChange = { zeroConfirmed = it })
                Text("روی بسته نوشته: کربوهیدرات کل ۰")
            }
            BigButton("این خوراکی را اضافه کن",
                enabled = customName.isNotBlank()) {
                onAddCustomFood(customName, customCarbs, customAmount,
                    customEaten, zeroConfirmed, false)
            }
            if (customName.isBlank()) {
                InfoCard("اول اسم خوراکی را بنویس.", Tone.WARN)
            }
            SecondaryButton("کربوهیدرات کل روی بسته نوشته نشده",
                enabled = customName.isNotBlank()) {
                onAddCustomFood(customName, "", "", customEaten, false, true)
            }
        }
    }
}

@Composable
private fun FoodRow(food: FoodUiItem, onQuantityChange: (String, Double) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(24.dp),
        border = if (food.quantity > 0) BorderStroke(
            2.dp, MaterialTheme.colorScheme.primary) else null,
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = if (food.quantity > 0)
                MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(food.nameFa, style = MaterialTheme.typography.titleMedium)
            Text(
                when {
                    food.unknownCarbs -> "${food.portionFa} — کربوهیدرات نامشخص (صفر حساب نمی‌شود)"
                    food.unitsFa != null -> "${food.portionFa} — ${food.unitsFa}"
                    else -> food.portionFa
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = { onQuantityChange(food.id, (food.quantity - food.quantityStep).coerceAtLeast(0.0)) },
                    enabled = food.quantity > 0,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                    modifier = Modifier.heightIn(min = 56.dp).widthIn(min = 72.dp)
                        .semantics { contentDescription = "کم کن: ${food.nameFa}" },
                ) { Text("−", style = MaterialTheme.typography.headlineMedium) }
                Text(
                    if (food.quantity == 0.0) "انتخاب نشده"
                    else "${faNumber(food.customaryAmount, if (food.customaryAmount % 1.0 == 0.0) 0 else 1)} ${food.customaryUnitFa}",
                    style = MaterialTheme.typography.titleLarge,
                )
                Button(
                    onClick = { onQuantityChange(food.id, food.quantity + food.quantityStep) },
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                    modifier = Modifier.heightIn(min = 56.dp).widthIn(min = 72.dp)
                        .semantics { contentDescription = "زیاد کن: ${food.nameFa}" },
                ) { Text("+", style = MaterialTheme.typography.headlineMedium) }
            }
            if (food.gramsPerReference != null && food.gramsPerReference > 0) {
                // Keyed by food only: typing must not be overwritten
                // by recomposition. External +/- changes sync via the
                // tracked quantity below.
                var gramsText by remember(food.id) { mutableStateOf("") }
                var gramsFocused by remember(food.id) { mutableStateOf(false) }
                // Sync from +/- only while NOT typing: overwriting the
                // field mid-tap made the first tap/keystroke vanish.
                LaunchedEffect(food.quantity, gramsFocused) {
                    if (!gramsFocused) {
                        val typedQuantity = gramsText.toDoubleOrNull()
                            ?.div(food.gramsPerReference)
                        if (typedQuantity == null ||
                            kotlin.math.abs(typedQuantity - food.quantity) > 0.001
                        ) {
                            gramsText = if (food.quantity > 0) {
                                val g = food.quantity * food.gramsPerReference
                                val r = kotlin.math.round(g * 10) / 10
                                if (r % 1.0 == 0.0) r.toLong().toString()
                                else r.toString()
                            } else ""
                        }
                    }
                }
                BigNumberField(
                    gramsText,
                    { raw ->
                        gramsText = raw
                        val grams = raw.toDoubleOrNull()
                        when {
                            grams != null && grams > 0 ->
                                onQuantityChange(
                                    food.id, grams / food.gramsPerReference)
                            grams == 0.0 || raw.isBlank() ->
                                /* test48: clearing the weight clears
                                   the selection too. */
                                onQuantityChange(food.id, 0.0)
                        }
                    },
                    "با ترازو چند گرم شد؟ (اختیاری)",
                    helperFa = "وزن واقعی دقیق‌تر است؛ برنامه خودش حساب می‌کند.",
                    decimal = true,
                    modifier = Modifier.onFocusChanged {
                        gramsFocused = it.isFocused
                    },
                )
            }
            /* Illness-day warning inside the selected food's own
             * card: clear, always expanded, with a simple
             * alternative — and never a ban or a blocked button. */
            food.illnessWarningFa?.let { warning ->
                InfoCard(
                    warning, Tone.WARN,
                    titleFa = "هشدار غذای بیماری",
                    alwaysExpanded = true,
                )
            }
        }
    }
}

/**
 * Step 2 — exactly one glucose state. NeedsFresh shows an EMPTY field
 * and no «use the old reading» button; FreshReady shows which reading
 * is used; ZeroCarb never applies a stale reading to a calculation.
 */
@Composable
fun MealGlucoseScreen(
    need: GlucoseNeedUi,
    errorFa: String?,
    saving: Boolean,
    onSubmitGlucose: (String, String) -> Unit,
    onContinueWithoutGlucose: (String) -> Unit,
    onWantFreshGlucose: () -> Unit,
    onBack: () -> Unit,
) {
    var glucose by remember { mutableStateOf("") }
    var explanation by remember { mutableStateOf("") }
    Page(
        bottomBar = {
            when (need) {
                is GlucoseNeedUi.NeedsFresh -> BigButton(
                    "ادامه", enabled = glucose.isNotBlank() && !saving,
                    iconRes = R.drawable.ic_droplet,
                ) { onSubmitGlucose(glucose, explanation) }
                is GlucoseNeedUi.FreshReady -> {
                    BigButton(
                        "ادامه", enabled = !saving,
                        iconRes = R.drawable.ic_check_circle,
                    ) { onContinueWithoutGlucose(explanation) }
                    SecondaryButton("قند تازه می‌گیرم", iconRes = R.drawable.ic_droplet) {
                        onWantFreshGlucose()
                    }
                }
                is GlucoseNeedUi.ZeroCarb -> BigButton(
                    "ادامه", enabled = !saving,
                    iconRes = R.drawable.ic_check_circle,
                ) {
                    if (glucose.isBlank()) onContinueWithoutGlucose(explanation)
                    else onSubmitGlucose(glucose, explanation)
                }
            }
            SecondaryButton("برگرد به خوراکی", iconRes = R.drawable.ic_back) { onBack() }
        },
    ) {
        ScreenTitle("قند")
        androidx.compose.material3.OutlinedTextField(
            value = explanation, onValueChange = { explanation = it },
            label = { Text("توضیح (اختیاری)") },
            modifier = Modifier.fillMaxWidth(),
        )
        when (need) {
            is GlucoseNeedUi.NeedsFresh -> {
                InfoCard(need.messageFa, Tone.WARN, titleFa = "قند تازه بگیر")
                BigNumberField(glucose, { glucose = it }, "عدد قند تازه", errorFa = errorFa)
            }
            is GlucoseNeedUi.FreshReady -> {
                InfoCard(need.messageFa, Tone.GOOD, titleFa = "قند تازه داریم")
            }
            is GlucoseNeedUi.ZeroCarb -> {
                InfoCard(need.messageFa, Tone.GOOD, titleFa = "انسولین غذا نمی‌خواهد")
                BigNumberField(glucose, { glucose = it }, "عدد قند الان (اگر گرفتی)", errorFa = errorFa)
            }
        }
    }
}

/**
 * Step 3 — the decision. One outcome, one action set:
 * Inject -> زدم/نزدم. NoInject -> ثبت بدون انسولین (no inject button).
 * Ask/Recheck -> no dose is shown as an instruction at all.
 */
@Composable
private fun WarningAckRow(
    checked: Boolean,
    labelFa: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable { onCheckedChange(!checked) }
            .semantics { contentDescription = labelFa }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(labelFa, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun DoseResultScreen(
    decision: DoseDecisionUi,
    saving: Boolean,
    onInjected: (String, String) -> Unit,
    onNotInjected: () -> Unit,
    onSaveNoInsulin: () -> Unit,
    onAskDone: () -> Unit,
    onRecheck: () -> Unit,
    onWarningsAck: (Boolean) -> Unit = {},
    onAskSaveNoInsulin: () -> Unit = {},
    todayInjectionsFa: List<String> = emptyList(),
    injectionWarningFa: String? = null,
    onMergeWithFood: () -> Unit = {},
    inlineNoticeFa: String? = null,
    onDismissNotice: () -> Unit = {},
    manualTimeHhMm: String? = null,
    nowTimeHhMm: String = "12:00",
    onManualTimeChanged: (String?) -> Unit = {},
    onDefer: () -> Unit = {},
    onSuggestionFeedback: (String, Boolean) -> Unit = { _, _ -> },
) {
    var ack by remember(decision) { mutableStateOf(false) }
    var ketoneNoStrip by remember(decision) { mutableStateOf(false) }
    var actual by remember(decision) { mutableStateOf("") }
    var duplicateReason by remember(decision) { mutableStateOf("") }
    val warnings = when (decision) {
        is DoseDecisionUi.Inject -> decision.warningsFa
        is DoseDecisionUi.NoInject -> decision.warningsFa
        else -> emptyList()
    }
    val duplicate = when (decision) {
        is DoseDecisionUi.Inject -> decision.duplicateWarning
        is DoseDecisionUi.NoInject -> decision.duplicateWarning
        else -> false
    }
    val canAct = warnings.isEmpty() || ack
    /* test63: typing the proposed units themselves (13 = 13)
       must not demand a reason; the gate says what is missing. */
    val resultGate = confirmInjectGate(
        actual,
        (decision as? DoseDecisionUi.Inject)?.unitsFa
            ?.let { parseDecimalInput(it) },
        duplicate, duplicateReason, canAct,
    )
    Page(
        bottomBar = {
            inlineNoticeFa?.let { notice ->
                InlineNoticeBanner(notice, onDismissNotice)
            }
            if (decision is DoseDecisionUi.Inject &&
                !resultGate.enabled && !saving) {
                resultGate.hintFa?.let { hint ->
                    Text(hint, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error)
                }
            }
            when (decision) {
                is DoseDecisionUi.Inject -> {
                    /* test61: primary full-width; the two secondary
                       actions share one equal row with short
                       horizontal labels (never vertical letters). */
                    BigButton(
                        if (decision.bedtimeChoice)
                            "چیزی نمی‌خورد؛ زدم، ثبت کن"
                        else "زدم، ثبت کن",
                        enabled = !saving && resultGate.enabled,
                        iconRes = R.drawable.ic_check_circle,
                    ) { onInjected(actual, duplicateReason) }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SecondaryButton(
                            "نزدم", enabled = !saving && canAct,
                            modifier = Modifier.weight(1f),
                        ) { onNotInjected() }
                        SecondaryButton(
                            "۱۰ دقیقه دیگر",
                            enabled = !saving && canAct,
                            iconRes = R.drawable.ic_clock,
                            modifier = Modifier.weight(1f),
                        ) { onDefer() }
                    }
                }
                is DoseDecisionUi.NoInject -> BigButton(
                    "ثبت غذا، انسولین نمی‌خواهد", enabled = !saving && canAct,
                    iconRes = R.drawable.ic_check_circle,
                ) { onSaveNoInsulin() }
                is DoseDecisionUi.Ask -> {
                    BigButton(
                        "ثبت بدون انسولین",
                        iconRes = R.drawable.ic_check_circle,
                    ) { onAskSaveNoInsulin() }
                    SecondaryButton(
                        "بدون ثبت برگرد", iconRes = R.drawable.ic_home,
                    ) { onAskDone() }
                }
                is DoseDecisionUi.RecheckGlucose -> BigButton(
                    "ثبت قند تازه", iconRes = R.drawable.ic_droplet,
                ) { onRecheck() }
            }
        },
    ) {
        when (decision) {
            is DoseDecisionUi.Inject -> {
                InfoCard(decision.reasonFa, Tone.ACCENT,
                    titleFa = "${decision.unitsFa} واحد بزن",
                    summaryFa = decision.summaryFa)
                decision.learningNoteFa?.let { note ->
                    InfoCard(
                        note, Tone.ACCENT,
                        titleFa = "پیشنهاد برای مشورت با پزشک",
                        alwaysExpanded = true,
                    )
                }
                decision.learningSuggestion?.let { sug ->
                    LearningSuggestionCard(sug, onSuggestionFeedback)
                }
                if (decision.canMergeWithFood) {
                    SecondaryButton(
                        if (decision.bedtimeChoice)
                            "می‌خواهد بخورد: انتخاب خوراکی"
                        else "غذا می‌خواهد بخورد",
                        iconRes = R.drawable.ic_food,
                    ) { onMergeWithFood() }
                    Text(
                        "اگر غذا می‌خورد، اصلاحی را جدا نزن؛ با دوز غذا یکجا حساب می‌شود.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                decision.warningsFa.distinct().forEach {
                    InfoCard(it, Tone.WARN, titleFa = "توجه", alwaysExpanded = true)
                }
            }
            is DoseDecisionUi.NoInject -> {
                InfoCard(decision.reasonFa, Tone.GOOD, titleFa = "نزن، لازم نیست",
                    summaryFa = decision.summaryFa)
                decision.learningNoteFa?.let { note ->
                    InfoCard(
                        note, Tone.ACCENT,
                        titleFa = "پیشنهاد برای مشورت با پزشک",
                        alwaysExpanded = true,
                    )
                }
                decision.learningSuggestion?.let { sug ->
                    LearningSuggestionCard(sug, onSuggestionFeedback)
                }
                decision.warningsFa.distinct().forEach {
                    InfoCard(it, Tone.WARN, titleFa = "توجه", alwaysExpanded = true)
                }
            }
            is DoseDecisionUi.Ask -> {
                InfoCard(decision.reasonFa, Tone.DANGER,
                    titleFa = decision.titleFa
                        ?: "الان دوز خودکار نزن؛ قدم بعدی این است",
                    summaryFa = decision.summaryFa, alwaysExpanded = true)
            }
            is DoseDecisionUi.RecheckGlucose -> {
                InfoCard(decision.reasonFa, Tone.DANGER, titleFa = decision.titleFa ?: "اول قند را دوباره بگیر",
                    summaryFa = decision.summaryFa, alwaysExpanded = true)
            }
        }
        if (warnings.isNotEmpty()) {
            WarningAckRow(
                checked = ack,
                labelFa = if ((decision as? DoseDecisionUi.Inject)
                        ?.requiresInputRecheck == true) {
                    "قند و مقدار غذا را دوباره چک کردم"
                } else "هشدارها را خواندم و مطمئنم",
            ) { ack = it; onWarningsAck(it) }
        }
        if (warnings.any { it.contains("کتون") && it.contains("تست") }) {
            SecondaryButton("نوار ندارم") { ketoneNoStrip = true }
            if (ketoneNoStrip) {
                InfoCard(
                    ir.ckar.diabetesapp.domain.KETONE_NO_STRIP_DETAIL_FA,
                    Tone.DANGER, titleFa = "نوار نداری؛ این کار را بکن",
                    summaryFa = ir.ckar.diabetesapp.domain.KETONE_NO_STRIP_SHORT_FA,
                    alwaysExpanded = true,
                )
            }
        }
        if (decision is DoseDecisionUi.Inject || decision is DoseDecisionUi.NoInject) {
            EntryTimeSelector(
                defaultLabelFa = "الان",
                manualTimeHhMm = manualTimeHhMm,
                initialPickerHhMm = nowTimeHhMm,
                pickerTitleFa = "ساعت واقعی غذا یا تزریق",
                onTimeChanged = onManualTimeChanged,
            )
        }
        TodayAccordion("تزریق‌های امروز", todayInjectionsFa, injectionWarningFa)
        if (decision is DoseDecisionUi.Inject) {
            BigNumberField(actual, { actual = it },
                "عدد واقعی که زدی (اگر با پیشنهاد فرق دارد)", decimal = true)
        }
        /* test42: the reason box is always here on an inject card.
           A clash can also appear at confirm time (manual stamp
           moved, another phone logged a rapid); the caregiver must
           always have somewhere to write the reason. */
        if (decision is DoseDecisionUi.Inject) {
            if (duplicate) InfoCard(
                "از تزریق سریع قبلی هنوز زیاد نگذشته. اگر مطمئنی " +
                    "همین یک تزریق است، دلیلش را بنویس؛ مثلاً: " +
                    "اصلاحی با میان‌وعده یکجا شد. اصلاحی جدا نزن.",
                Tone.DANGER, titleFa = "هشدار دوز تکراری",
                alwaysExpanded = true,
            )
            OutlinedTextField(
                value = duplicateReason, onValueChange = { duplicateReason = it },
                label = {
                    Text(
                        if (duplicate || actual.isNotBlank()) {
                            "دلیل ادامه (لازم است)"
                        } else "دلیل (اگر لازم شد بنویس)"
                    )
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            )
        }
    }
}

/* test51: one plain learning suggestion — simple ratio, the
 * fixed «دوز را خودت عوض نکن» sentence, and the two feedback
 * buttons. Feedback only hides the card for a while on this
 * phone; it never changes dose/coefficient/basal or any alarm. */
@Composable
private fun LearningSuggestionCard(
    suggestion: LearningSuggestionUi,
    onSuggestionFeedback: (String, Boolean) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth()
            .testTag("learning_suggestion_card"),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = ir.ckar.diabetesapp.ui.components
                .tonePalette(
                    ir.ckar.diabetesapp.ui.components.Tone.ACCENT,
                    MaterialTheme.colorScheme.background.let {
                        (0.299 * it.red + 0.587 * it.green +
                            0.114 * it.blue) < 0.5
                    },
                ).container,
            contentColor = ir.ckar.diabetesapp.ui.components
                .tonePalette(
                    ir.ckar.diabetesapp.ui.components.Tone.ACCENT,
                    MaterialTheme.colorScheme.background.let {
                        (0.299 * it.red + 0.587 * it.green +
                            0.114 * it.blue) < 0.5
                    },
                ).content,
        ),
        shape = RoundedCornerShape(24.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            ir.ckar.diabetesapp.ui.components.tonePalette(
                ir.ckar.diabetesapp.ui.components.Tone.ACCENT,
                MaterialTheme.colorScheme.background.let {
                    (0.299 * it.red + 0.587 * it.green +
                        0.114 * it.blue) < 0.5
                },
            ).border,
        ),
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "پیشنهاد برای مشورت با پزشک",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                suggestion.textFa,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                suggestion.evidenceFa,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "این را با دکتر در میان بگذار. خودت دوز را عوض نکن.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(
                    "با دکتر مطرح شد",
                    modifier = Modifier.weight(1f)
                        .testTag("suggestion_doctor_done_button"),
                ) { onSuggestionFeedback(suggestion.id, true) }
                SecondaryButton(
                    "فعلاً نبینم",
                    modifier = Modifier.weight(1f)
                        .testTag("suggestion_hide_button"),
                ) { onSuggestionFeedback(suggestion.id, false) }
            }
        }
    }
}

/** Pending confirmation (also reachable from Home / notification). */
@Composable
fun ConfirmPendingScreen(
    detailFa: String,
    saving: Boolean,
    onInjected: (String, String) -> Unit,
    onNotInjected: () -> Unit,
    onStillNotYet: () -> Unit,
    warningsFa: List<String> = emptyList(),
    duplicateWarning: Boolean = false,
    onWarningsAck: (Boolean) -> Unit = {},
    todayInjectionsFa: List<String> = emptyList(),
    injectionWarningFa: String? = null,
    inlineNoticeFa: String? = null,
    onDismissNotice: () -> Unit = {},
    manualTimeHhMm: String? = null,
    nowTimeHhMm: String = "12:00",
    onManualTimeChanged: (String?) -> Unit = {},
    onDefer: () -> Unit = {},
    proposedUnits: Double? = null,
    storedDuplicateReason: String = "",
) {
    var actual by remember(detailFa) { mutableStateOf("") }
    /* test63: a reason already written on the record is shown in
       the field (visible + editable), not demanded again blank. */
    var duplicateReason by remember(detailFa, storedDuplicateReason) {
        mutableStateOf(storedDuplicateReason)
    }
    var ack by remember(detailFa) { mutableStateOf(false) }
    val canAct = warningsFa.isEmpty() || ack
    val gate = confirmInjectGate(
        actual, proposedUnits, duplicateWarning, duplicateReason, canAct)
    Page(
        bottomBar = {
            inlineNoticeFa?.let { notice ->
                InlineNoticeBanner(notice, onDismissNotice)
            }
            if (!gate.enabled && !saving) {
                gate.hintFa?.let { hint ->
                    Text(hint, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error)
                }
            }
            BigButton(
                "زدم، ثبت کن", enabled = !saving && gate.enabled,
                iconRes = R.drawable.ic_check_circle,
            ) { onInjected(actual, duplicateReason) }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SecondaryButton(
                    "نزدم", enabled = !saving && canAct, modifier = Modifier.weight(1f),
                ) { onNotInjected() }
                SecondaryButton(
                    "۱۰ دقیقه دیگر", iconRes = R.drawable.ic_clock,
                    /* test74 (U73-02): defer obeys the same gate
                       as «زدم/نزدم» (warning tick included). */
                    enabled = !saving && canAct,
                    modifier = Modifier.weight(1f),
                ) { onDefer() }
            }
        },
    ) {
        ScreenTitle("انسولین را زدی؟")
        InfoCard(detailFa, Tone.WARN, alwaysExpanded = true)
        TodayAccordion("تزریق‌های امروز", todayInjectionsFa, injectionWarningFa)
        warningsFa.distinct().forEach {
            InfoCard(it, Tone.WARN, titleFa = "توجه", alwaysExpanded = true)
        }
        if (duplicateWarning) {
            InfoCard(
                "از تزریق سریع قبلی هنوز زیاد نگذشته. اگر مطمئنی " +
                    "همین یک تزریق است، دلیلش را بنویس؛ مثلاً: " +
                    "اصلاحی با میان‌وعده یکجا شد. اصلاحی جدا نزن.",
                Tone.DANGER, titleFa = "هشدار دوز تکراری",
                alwaysExpanded = true,
            )
        }
        if (warningsFa.isNotEmpty()) {
            WarningAckRow(
                checked = ack,
                labelFa = "هشدارها را خواندم و مطمئنم",
            ) { ack = it; onWarningsAck(it) }
        }
        /* test63: the reason field sits right under its warning,
           always visible — never below the fold. */
        OutlinedTextField(
            value = duplicateReason, onValueChange = { duplicateReason = it },
            label = {
                Text(
                    if (duplicateWarning) "دلیل (لازم است — اینجا بنویس)"
                    else "دلیل (اگر عدد واقعی فرق دارد لازم است)"
                )
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        )
        EntryTimeSelector(
            defaultLabelFa = "الان زدم",
            manualTimeHhMm = manualTimeHhMm,
            initialPickerHhMm = nowTimeHhMm,
            pickerTitleFa = "ساعت واقعی تزریق",
            onTimeChanged = onManualTimeChanged,
        )
        BigNumberField(actual, { actual = it },
            "عدد واقعی که زدی (اگر با پیشنهاد فرق دارد)", decimal = true)
    }
}

@Composable
private fun InlineNoticeBanner(messageFa: String, onDismiss: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            androidx.compose.material3.Icon(
                androidx.compose.ui.res.painterResource(R.drawable.ic_warning),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                messageFa,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("دیدم", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Preview(showBackground = true, locale = "fa")
@Composable
private fun ResultPreview() {
    DiabetesTheme {
        DoseResultScreen(
            decision = DoseDecisionUi.Inject("۱", "نمونه: برای این خوراکی ۱ واحد کافی است."),
            saving = false, onInjected = { _, _ -> }, onNotInjected = {}, onSaveNoInsulin = {}, onAskDone = {}, onRecheck = {},
        )
    }
}

package com.hisabbondhu.app.ui.screens.mess

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hisabbondhu.app.R
import com.hisabbondhu.app.data.repo.MessView
import com.hisabbondhu.app.domain.DayMeals
import com.hisabbondhu.app.domain.MessMember
import com.hisabbondhu.app.ui.appViewModel
import com.hisabbondhu.app.ui.components.AppTopBar
import com.hisabbondhu.app.ui.components.SectionCard
import com.hisabbondhu.app.ui.num
import com.hisabbondhu.app.ui.qty
import java.time.LocalDate

@StringRes
fun mealName(slot: Int): Int = when (slot) {
    0 -> R.string.meal_breakfast
    1 -> R.string.meal_lunch
    else -> R.string.meal_dinner
}

/** The meals this mess cooks on [day]. */
fun MessView.slotsOn(day: Long): List<Int> = rules.weightsOn(day).let { w -> w.indices.filter { w[it] > 0 } }

/** Who eats what: one day with switches, or the whole month as a grid. */
@Composable
fun MealsScreen() {
    val vm = appViewModel { c, _ -> MessViewModel(c) }
    val view by vm.view.collectAsStateWithLifecycle()
    MessMessages(vm)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var day by rememberSaveable { mutableLongStateOf(Long.MIN_VALUE) }
    var editing by remember { mutableStateOf<Pair<MessMember, Long>?>(null) }

    Scaffold(topBar = { AppTopBar(stringResource(R.string.mess_meal_sheet)) }) { padding ->
        val v = view ?: return@Scaffold
        // A member plans ahead, the manager looks at today.
        LaunchedEffect(Unit) { if (day == Long.MIN_VALUE) day = if (v.manager) v.today else v.rules.firstOpenDay(com.hisabbondhu.app.core.Dates.now()) }
        if (day == Long.MIN_VALUE) return@Scaffold
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = tab) {
                Tab(tab == 0, { tab = 0 }, text = { Text(stringResource(R.string.mess_by_day)) })
                Tab(tab == 1, { tab = 1 }, text = { Text(stringResource(R.string.mess_by_month)) }, modifier = Modifier.testTag("meal_grid"))
            }
            if (tab == 0) {
                DayList(v, day, onDay = { day = it }, onEdit = { editing = it to day }) { member, meals ->
                    vm.run { setMeals(member.id, listOf(day), meals) }
                }
            } else {
                MonthGrid(v, day, onDay = { day = it }) { member, d -> editing = member to d }
            }
        }
        editing?.let { (member, from) ->
            MealSheet(v, member, from, vm.busy, onDismiss = { editing = null }) { days, meals ->
                vm.run(R.string.mess_meals_saved, onDone = { editing = null }) { setMeals(member.id, days, meals) }
            }
        }
    }
}

@Composable
private fun DayList(v: MessView, day: Long, onDay: (Long) -> Unit, onEdit: (MessMember) -> Unit, onChange: (MessMember, DayMeals) -> Unit) {
    val slots = v.slotsOn(day)
    val present = v.members.filter { it.presentOn(day) }.sortedByDescending { it.id == v.me }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Stepper(
                when (day) {
                    v.today -> stringResource(R.string.mess_today, dayText(day))
                    v.today + 1 -> stringResource(R.string.mess_tomorrow, dayText(day))
                    else -> dayText(day)
                },
                { onDay(day - 1) }, { onDay(day + 1) }, Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        item { SectionCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { Plates(v, day) } }
        item {
            Text(
                if (v.manager) stringResource(R.string.mess_meals_help) else stringResource(R.string.mess_meals_help_member, num(v.rules.cutoff - 12)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        items(present, key = { it.id }) { member ->
            val meals = v.book.mealsOn(member, day) ?: return@items
            val can = v.canChangeMeals(member, day)
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (member.id == v.me) stringResource(R.string.mess_me, member.name) else member.name,
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    val guests = meals.guests.sum()
                    if (guests > 0) Text(stringResource(R.string.mess_guests_short, num(guests)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.mess_meal_count, qty(meals.count(v.rules.weightsOn(day)))), style = MaterialTheme.typography.labelLarge)
                    if (can) IconButton(onClick = { onEdit(member) }, modifier = Modifier.testTag("meal_more")) { Icon(Icons.Rounded.Tune, stringResource(R.string.mess_meal_more)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    slots.forEach { i ->
                        val part = meals.slots[i]
                        FilterChip(
                            selected = part > 0,
                            enabled = can,
                            onClick = { onChange(member, meals.copy(slots = meals.slots.with(i, if (part > 0) 0 else DayMeals.FULL))) },
                            label = { Text(stringResource(mealName(i)) + if (part in 1 until DayMeals.FULL) " ½" else "") },
                            modifier = Modifier.testTag("meal_$i"),
                        )
                    }
                }
                HorizontalDivider(Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

/** Plates to cook for each meal of [day]. */
@Composable
fun Plates(v: MessView, day: Long) {
    val plates = v.book.platesOn(day)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        v.slotsOn(day).forEach { i ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(qty(plates[i]), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(stringResource(mealName(i)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun List<Int>.with(index: Int, value: Int): List<Int> = mapIndexed { i, old -> if (i == index) value else old }

@Composable
private fun MonthGrid(v: MessView, day: Long, onDay: (Long) -> Unit, onCell: (MessMember, Long) -> Unit) {
    val month = v.rules.monthOf(day)
    val days = v.rules.days(month)
    val members = v.members.filter { it.daysIn(days) > 0 }
    val across = rememberScrollState()
    val cell = 42.dp
    Column(Modifier.fillMaxSize()) {
        Stepper(
            monthText(month),
            { onDay(v.rules.days(month.minusMonths(1)).first) }, { onDay(v.rules.days(month.plusMonths(1)).first) },
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
        Text(
            stringResource(R.string.mess_grid_help),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Column(Modifier.width(104.dp)) {
                GridText("", Modifier.fillMaxWidth(), bold = true)
                members.forEach { GridText(it.name, Modifier.fillMaxWidth().padding(start = 12.dp), start = true) }
            }
            Column(Modifier.weight(1f).horizontalScroll(across)) {
                Row {
                    days.forEach { d ->
                        GridText(
                            num(LocalDate.ofEpochDay(d).dayOfMonth),
                            Modifier.width(cell).then(if (d == v.today) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier),
                            bold = true,
                        )
                    }
                }
                members.forEach { m ->
                    Row {
                        days.forEach { d ->
                            val meals = v.book.mealsOn(m, d)
                            val weights = v.rules.weightsOn(d)
                            val count = meals?.count(weights) ?: 0
                            val color = when {
                                meals == null -> MaterialTheme.colorScheme.surface
                                count == 0L -> MaterialTheme.colorScheme.errorContainer
                                count != DayMeals().count(weights) -> MaterialTheme.colorScheme.tertiaryContainer
                                else -> MaterialTheme.colorScheme.surface
                            }
                            val open = v.canChangeMeals(m, d)
                            Box(Modifier.width(cell).background(color).clickable(enabled = open) { onCell(m, d) }) {
                                // Days to come are only a plan, so they look lighter.
                                GridText(if (meals == null) "–" else qty(count), Modifier.fillMaxWidth(), faint = d > v.today)
                            }
                        }
                    }
                }
            }
            Column(Modifier.width(56.dp)) {
                GridText(stringResource(R.string.total), Modifier.fillMaxWidth(), bold = true)
                val sums = v.month(month)
                members.forEach { GridText(qty(sums?.of(it.id)?.meals ?: 0), Modifier.fillMaxWidth(), bold = true) }
            }
        }
    }
}

@Composable
private fun GridText(text: String, modifier: Modifier, bold: Boolean = false, start: Boolean = false, faint: Boolean = false) {
    Text(
        text,
        modifier = modifier.height(40.dp).padding(top = 10.dp),
        style = MaterialTheme.typography.bodySmall,
        fontWeight = if (bold) FontWeight.Bold else null,
        color = if (faint) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
        textAlign = if (start) TextAlign.Start else TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Half meals, guests, and the same for several days: going home for a week. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MealSheet(v: MessView, member: MessMember, from: Long, busy: Boolean, onDismiss: () -> Unit, onSave: (List<Long>, DayMeals) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        MealEditor(v, member, from, busy, onSave)
    }
}

@Composable
fun MealEditor(v: MessView, member: MessMember, from: Long, busy: Boolean, onSave: (List<Long>, DayMeals) -> Unit) {
    var meals by remember { mutableStateOf(v.book.mealsOn(member, from) ?: DayMeals()) }
    var count by remember { mutableIntStateOf(1) }
    val days = (from until from + count).filter { v.canChangeMeals(member, it) }
    Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(member.name, style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { meals = DayMeals.OFF }, modifier = Modifier.testTag("meals_off")) { Text(stringResource(R.string.mess_all_off)) }
            OutlinedButton(onClick = { meals = DayMeals() }) { Text(stringResource(R.string.mess_all_on)) }
        }
        v.slotsOn(from).forEach { i ->
            Column {
                Text(stringResource(mealName(i)), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf(DayMeals.FULL to R.string.mess_full, DayMeals.HALF to R.string.mess_half, 0 to R.string.mess_off).forEach { (part, label) ->
                        FilterChip(meals.slots[i] == part, { meals = meals.copy(slots = meals.slots.with(i, part)) }, { Text(stringResource(label)) })
                    }
                }
                Counter(stringResource(R.string.mess_guests), meals.guests[i], 0..DayMeals.MAX_GUESTS) { meals = meals.copy(guests = meals.guests.with(i, it)) }
            }
        }
        HorizontalDivider()
        Counter(stringResource(R.string.mess_for_days), count, 1..MAX_DAYS, tag = "days") { count = it }
        Text(
            if (count == 1) dayText(from) else stringResource(R.string.mess_day_range, dayText(from), dayText(from + count - 1)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = { onSave(days, meals) }, enabled = !busy && days.isNotEmpty(), modifier = Modifier.fillMaxWidth().height(52.dp).testTag("meals_save")) {
            Text(stringResource(R.string.save))
        }
    }
}

@Composable
private fun Counter(label: String, value: Int, range: IntRange, tag: String? = null, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        IconButton(onClick = { onChange(value - 1) }, enabled = value > range.first) { Icon(Icons.Rounded.Remove, stringResource(R.string.mess_less) + ": " + label) }
        Text(num(value), style = MaterialTheme.typography.titleMedium)
        IconButton(onClick = { onChange(value + 1) }, enabled = value < range.last, modifier = if (tag == null) Modifier else Modifier.testTag(tag)) {
            Icon(Icons.Rounded.Add, stringResource(R.string.mess_more) + ": " + label)
        }
    }
}

/** What the server takes from a member at once. */
private const val MAX_DAYS = 60

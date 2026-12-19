package com.senplo.plocare.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import plocare.shared.generated.resources.Res
import plocare.shared.generated.resources.ic_page_next
import plocare.shared.generated.resources.ic_page_prev

/** Monday first, as in every calendar of the app. */
internal val koreanWeekdays: List<String> = listOf("월", "화", "수", "목", "금", "토", "일")

/** The weeks of the month that starts on [firstDay], Monday first; null fills the days of other months. */
internal fun monthWeeks(firstDay: LocalDate): List<List<LocalDate?>> {
    val next = firstDay.plus(1, DateTimeUnit.MONTH)
    val days = generateSequence(firstDay) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it < next }.toList()
    val cells = List<LocalDate?>(firstDay.dayOfWeek.isoDayNumber - 1) { null } + days
    return cells.chunked(7).map { week -> week + List(7 - week.size) { null } }
}

/** One month at a time, with only the days of [range] selectable. Without a selection it opens at the end of [range]. */
@Composable
internal fun PloCareMonthCalendar(selected: LocalDate?, range: ClosedRange<LocalDate>, onSelect: (LocalDate) -> Unit) {
    var month by remember { mutableStateOf((selected ?: range.endInclusive).let { LocalDate(it.year, it.month, 1) }) }
    val previous = month.minus(1, DateTimeUnit.DAY)
    val next = month.plus(1, DateTimeUnit.MONTH)
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MonthArrow(Res.drawable.ic_page_prev, "이전 달", enabled = previous >= range.start) {
                month = LocalDate(previous.year, previous.month, 1)
            }
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    text = "${month.year}년 ${month.month.number}월",
                    style = PloCareTheme.typography.labelLarge,
                    color = PloCareColor.TextMain,
                )
            }
            MonthArrow(Res.drawable.ic_page_next, "다음 달", enabled = next <= range.endInclusive) { month = next }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            koreanWeekdays.forEach { day ->
                Text(
                    text = day,
                    style = PloCareTheme.typography.labelMidMedium,
                    color = PloCareColor.Black50Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        monthWeeks(month).forEach { week ->
            Row(modifier = Modifier.fillMaxWidth()) {
                week.forEach { date ->
                    if (date == null) {
                        Box(modifier = Modifier.weight(1f))
                    } else {
                        PloCareDateCell(
                            dayText = date.day.toString(),
                            state = when (date) {
                                selected -> PloCareDateCellState.Selected
                                in range -> PloCareDateCellState.Active
                                else -> PloCareDateCellState.Disabled
                            },
                            onClick = { onSelect(date) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthArrow(icon: DrawableResource, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            tint = if (enabled) PloCareColor.TextMain else PloCareColor.Black40Ghost,
        )
    }
}

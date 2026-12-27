package com.senplo.plocare.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.senplo.plocare.domain.filter.FilterType
import com.senplo.plocare.domain.filter.PurifierModelCatalogEntry
import com.senplo.plocare.domain.filter.searchModels
import com.senplo.plocare.network.ApiException
import com.senplo.plocare.network.serverFailureMessage
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonSize
import com.senplo.plocare.ui.components.PloCareChip
import com.senplo.plocare.ui.components.PloCareTextField
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import plocare.shared.generated.resources.Res
import plocare.shared.generated.resources.ic_check_thin
import plocare.shared.generated.resources.ic_chevron_forward
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The server's model catalog, read once and kept while the app runs. */
@Stable
class ModelCatalogStore(private val read: suspend () -> List<PurifierModelCatalogEntry>) {
    sealed interface State {
        data object Loading : State

        data class Ready(val models: List<PurifierModelCatalogEntry>) : State

        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

    suspend fun load() {
        if (_state.value is State.Ready) return
        _state.value = State.Loading
        readOnce()
    }

    /** Reads again after a failure until the catalog is there; the failure stays visible meanwhile. */
    suspend fun loadUntilReady(retryAfter: Duration = 5.seconds) {
        load()
        while (_state.value !is State.Ready) {
            delay(retryAfter)
            if (_state.value !is State.Ready) readOnce()
        }
    }

    private suspend fun readOnce() {
        try {
            _state.value = State.Ready(read())
        } catch (e: ApiException) {
            // Another read can have succeeded meanwhile.
            if (_state.value !is State.Ready) _state.value = State.Failed(e.serverFailureMessage())
        }
    }
}

/** Adds a purifier: the catalog to choose a model from, and the start of the settings wizard. */
@Stable
class PurifierAdder(
    val catalog: ModelCatalogStore,
    /** The model code is blank when the user chooses the model later in the wizard. */
    val onAdd: (nickname: String, modelCode: String) -> Unit,
)

/**
 * Searchable list of the catalog models; no Figma frame. The caller scrolls it. [onMissing] is the way out for a
 * model that is not in the list.
 */
@Composable
internal fun ModelPicker(
    catalog: ModelCatalogStore,
    selectedId: String?,
    onSelect: (PurifierModelCatalogEntry) -> Unit,
    missingAction: String,
    onMissing: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val state by catalog.state.collectAsState()
    LaunchedEffect(catalog) { catalog.load() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (val current = state) {
            ModelCatalogStore.State.Loading -> Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = PloCareColor.GradientMain, strokeWidth = 2.dp)
                Text(text = "모델 목록을 불러오고 있어요", style = PloCareTheme.typography.labelLarge, color = PloCareColor.TextMain)
            }
            is ModelCatalogStore.State.Failed -> Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(PloCareColor.StatusAlertContainer, RoundedCornerShape(8.dp))
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = current.message, style = PloCareTheme.typography.labelMid, color = PloCareColor.TextMain)
                PloCareButton(text = "다시 시도", onClick = { scope.launch { catalog.load() } }, size = PloCareButtonSize.Small)
            }
            is ModelCatalogStore.State.Ready -> ModelList(current.models, selectedId, onSelect)
        }
        MissingModelRow(action = missingAction, onClick = onMissing)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelList(
    models: List<PurifierModelCatalogEntry>,
    selectedId: String?,
    onSelect: (PurifierModelCatalogEntry) -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    var query by rememberSaveable { mutableStateOf("") }
    var maker by rememberSaveable { mutableStateOf<String?>(null) }
    val makers = remember(models) { models.map { it.makerName }.distinct().sorted() }
    val found = remember(models, query, maker) {
        searchModels(models.filter { maker == null || it.makerName == maker }, query)
    }
    PloCareTextField(
        value = query,
        onValueChange = { query = it },
        placeholder = "제조사, 모델명, 모델 코드로 검색",
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
    )
    FlowRow(
        modifier = Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PloCareChip(text = "전체", selected = maker == null, onClick = { maker = null })
        makers.forEach { name -> PloCareChip(text = name, selected = maker == name, onClick = { maker = name }) }
    }
    if (found.isEmpty()) {
        Text(
            text = "찾는 모델이 없어요. 모델 코드의 일부만 입력해 보세요.",
            style = typography.labelMid,
            color = colors.Black50Muted,
            modifier = Modifier.padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        found.forEach { model ->
            val selected = model.id == selectedId
            val shape = RoundedCornerShape(12.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(if (selected) colors.SelectedCardSurface else colors.Black0Surface, shape)
                    .then(if (selected) Modifier.border(1.dp, colors.GradientMain, shape) else Modifier)
                    .selectable(selected = selected, role = Role.RadioButton) { onSelect(model) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = model.modelName,
                            style = typography.bodyLarge.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                            color = colors.TextMain,
                        )
                        Text(
                            text = "${model.makerName} • ${model.modelCode}",
                            style = typography.labelMidMedium,
                            color = colors.Black50Muted,
                        )
                    }
                    if (selected) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_check_thin),
                            contentDescription = null,
                            tint = colors.GradientMain,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                if (selected) FilterTags(catalogModelChoice(model).filters)
            }
        }
    }
}

@Composable
private fun MissingModelRow(action: String, onClick: () -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, colors.Black10, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = "목록에 없나요?", style = typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = colors.TextMain)
            Text(text = action, style = typography.labelLarge, color = colors.TextMain)
        }
        Icon(painter = painterResource(Res.drawable.ic_chevron_forward), contentDescription = null, tint = colors.Black50Muted)
    }
}

/** Figma 94:4155 filter composition tags. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FilterTags(filters: List<ModelFilterTag>) {
    val colors = PloCareColor
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        filters.forEach { filter ->
            Row(
                modifier = Modifier
                    .border(1.dp, colors.Black10, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .background(colors.filterTypeColor(filter.type), RoundedCornerShape(4.dp)),
                )
                Text(text = filter.label, style = PloCareTheme.typography.labelMidMedium, color = colors.TextMain)
            }
        }
    }
}

/** A model that is not in the catalog: its code, its filter kinds, and their cycles. No Figma frame. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DirectModelForm(
    code: String,
    onCodeChange: (String) -> Unit,
    cycles: Map<FilterType, Int?>,
    onCyclesChange: (Map<FilterType, Int?>) -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "모델 코드", style = typography.labelMid, color = colors.TextMain)
            PloCareTextField(
                value = code,
                onValueChange = { text -> onCodeChange(text.filter { it in ' '..'~' }.take(MODEL_CODE_LIMIT)) },
                placeholder = "예) CHP-7211N",
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                ),
            )
            Text(text = "정수기 옆면•뒷면 라벨에 적힌 영문•숫자예요", style = typography.labelMid, color = colors.GradientMain)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "들어 있는 필터", style = typography.labelMid, color = colors.TextMain)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                directFilterTypes.forEach { type ->
                    PloCareChip(
                        text = type.label,
                        selected = type in cycles,
                        onClick = { onCyclesChange(if (type in cycles) cycles - type else cycles + (type to null)) },
                    )
                }
            }
            Text(text = "종류를 모르면 '기타'를 골라 주세요", style = typography.labelMid, color = colors.GradientMain)
        }
        directFilterTypes.filter { it in cycles }.forEach { type ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = "${type.label} 교체 주기", style = typography.labelMid, color = colors.TextMain)
                FlowRow(
                    modifier = Modifier.selectableGroup().heightIn(min = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    directCycleOptions.forEach { months ->
                        PloCareChip(
                            text = cycleLabel(months),
                            selected = cycles[type] == months,
                            onClick = { onCyclesChange(cycles + (type to months)) },
                        )
                    }
                }
            }
        }
    }
}

/** The sensor and the app accept codes of up to 32 characters. */
private const val MODEL_CODE_LIMIT = 32

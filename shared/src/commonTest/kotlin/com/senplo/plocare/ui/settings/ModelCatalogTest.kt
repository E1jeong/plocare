package com.senplo.plocare.ui.settings

import com.senplo.plocare.domain.filter.DashboardFixtures
import com.senplo.plocare.domain.filter.FilterStagePreset
import com.senplo.plocare.domain.filter.FilterType
import com.senplo.plocare.domain.filter.MakerGroup
import com.senplo.plocare.domain.filter.ManagementType
import com.senplo.plocare.domain.filter.ModelPreset
import com.senplo.plocare.domain.filter.PurifierModelCatalogEntry
import com.senplo.plocare.domain.filter.findModelByCode
import com.senplo.plocare.domain.filter.searchModels
import com.senplo.plocare.sensor.SensorLabel
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class ModelCatalogTest {
    private fun preset(type: ManagementType?, months: Int?) = ModelPreset(
        type,
        listOf(
            FilterStagePreset(1, "네오센스", FilterType.COMPOSITE, months),
            FilterStagePreset(2, "나노트랩", FilterType.MEMBRANE, months?.times(2)),
        ),
    )

    private fun entry(id: String, maker: String, name: String, code: String, variants: List<String>, vararg presets: ModelPreset) =
        PurifierModelCatalogEntry(id, MakerGroup.MAJOR, maker, name, code, variants, presets.toList())

    private val icon = entry("1", "코웨이", "아이콘 정수기 2", "CP-7220N", listOf("CHP-7220N"), preset(null, 8))
    private val iconHot = entry("2", "코웨이", "아이콘 정수기 2", "CHP-7211N", emptyList(), preset(ManagementType.VISIT, 4), preset(ManagementType.SELF, 6))
    private val objet = entry("3", "LG전자", "오브제컬렉션", "WD523AWB", emptyList(), preset(ManagementType.VISIT_2M, 2))
    private val models = listOf(icon, iconHot, objet)

    private val connect = SensorRequest.Connect(SensorLabel("SENPLO_E0EFF4", "abcd1234"))

    @Test
    fun searchMatchesMakerNameCodeAndVariant() {
        assertEquals(models.toSet(), searchModels(models, " ").toSet())
        assertEquals(listOf(objet), searchModels(models, "lg"))
        // Models that share a name come in code order.
        assertEquals(listOf(iconHot, icon), searchModels(models, "코웨이 아이콘"))
        assertEquals(listOf(icon), searchModels(models, "chp7220"))
        assertEquals(listOf(icon), searchModels(models, "아이콘정수기 CP-7220n"))
        assertEquals(emptyList(), searchModels(models, "코웨이 WD523"))
    }

    @Test
    fun scannedCodeFindsTheModelAndKeepsTheCatalogSpelling() {
        assertEquals("CHP-7220N", findModelByCode(models, " CHP-7220N ")?.code)
        assertEquals(icon, findModelByCode(models, "chp7220n")?.model)
        assertEquals("CHP-7220N", findModelByCode(models, "chp7220n")?.code)
        assertNull(findModelByCode(models, "8801234567890"))
        assertNull(findModelByCode(models, "--"))
        // Two models that differ only in punctuation need the exact code.
        val twins = listOf(icon.copy(id = "8", modelCode = "A-1", variantCodes = emptyList()), icon.copy(id = "9", modelCode = "A1", variantCodes = emptyList()))
        assertNull(findModelByCode(twins, "a1"))
        assertEquals("9", findModelByCode(twins, "A1")?.model?.id)
    }

    @Test
    fun typeWithoutAScheduleGetsTheFiltersWithoutCycles() {
        assertEquals(listOf<Int?>(8, 16), icon.filtersFor(ManagementType.VISIT_4M).map { it.cycleMonths })
        assertEquals(listOf<Int?>(6, 12), iconHot.filtersFor(ManagementType.SELF).map { it.cycleMonths })
        assertEquals(listOf<Int?>(null, null), objet.filtersFor(ManagementType.SELF).map { it.cycleMonths })
    }

    @Test
    fun modelWithOneScheduleForEveryTypeNeedsNoManagementAnswer() {
        val draft = serverSettingsDraft(null, "CP-7220N")
        assertFalse(draft.asksManagement())
        val planned = draft.withCatalog(models)
        assertEquals(ManagementType.SELF, planned.management)
        assertFalse(planned.asksManagement())
        assertTrue(planned.canAdvance())
        assertTrue("모델명" to "아이콘 정수기 2" in planned.modelSummaryRows())
        assertTrue("모델 코드" to "CP-7220N" in planned.modelSummaryRows())

        // The sensor still needs the model, and the server fills the filters.
        val connected = planned.accept(connect)
        assertNull(connected.model)
        val input = assertNotNull(connected.accept(assertNotNull(connected.plannedModel)).setupInput("주방"))
        assertEquals("CP-7220N", input.modelCode)
        assertNull(input.filters)
    }

    @Test
    fun managementIsAskedAfterTheModelWhenTheScheduleDependsOnIt() {
        val connected = serverSettingsDraft(null).withCatalog(models).accept(connect).copy(step = SettingsStep.MODEL)
        val scanned = assertNotNull(connected.catalogModelScan(models, "CHP-7211N"))
        val draft = connected.accept(scanned)
        assertTrue(draft.asksManagement())
        assertFalse(draft.canAdvance())
        assertTrue(draft.copy(management = ManagementType.VISIT).canAdvance())
        assertEquals(setOf(ManagementType.SELF, ManagementType.VISIT), draft.knownModel.sortedManagementOptions().take(2).toSet())
        assertEquals("방문관리", draft.model.typeLabel(ManagementType.VISIT))
        assertEquals("방문관리 • 주기를 몰라요", sampleModelChoice.typeLabel(ManagementType.VISIT))
        assertEquals("제조사가 정한 교체 주기가 없어요", draft.model?.managementCaption(ManagementType.VISIT_2M))

        // A single published type is the first answer, and an answer the wizard gave does not stay for another model.
        assertEquals(ManagementType.VISIT_2M, draft.accept(assertNotNull(draft.catalogModelScan(models, "WD523AWB"))).management)
        val common = draft.accept(assertNotNull(draft.catalogModelScan(models, "CP-7220N")))
        assertEquals(ManagementType.SELF, common.management)
        assertNull(common.accept(scanned).management)
    }

    @Test
    fun unlistedModelIsRegisteredWithItsOwnFilters() {
        val draft = serverSettingsDraft(null).withCatalog(models).accept(connect).copy(step = SettingsStep.MODEL)
        assertNull(draft.catalogModelScan(models, "ZZ-100"))
        assertNull(directModelRequest("ZZ-100", emptyMap()))
        assertNull(directModelRequest(" ", mapOf(FilterType.SEDIMENT to 6)))
        val request = assertNotNull(directModelRequest(" ZZ-100 ", mapOf(FilterType.MEMBRANE to 12, FilterType.SEDIMENT to null)))
        assertEquals("ZZ-100", request.code)

        val chosen = draft.accept(request)
        assertEquals("ZZ-100 모델로 설정했어요", chosen.model?.recognizedHeadline())
        assertTrue(chosen.asksManagement())
        val filters = assertNotNull(chosen.copy(management = ManagementType.SELF).setupInput("")?.filters)
        assertEquals(listOf(1 to "세디먼트", 2 to "멤브레인"), filters.map { it.stage to it.name })
        assertEquals(listOf<Int?>(null, 12), filters.map { it.cycleMonths })
        assertEquals(listOf<Double?>(null, null), filters.map { it.ratedCapacityL })
    }

    @Test
    fun registeredPurifierTakesItsModelFromTheCatalog() {
        val sample = DashboardFixtures.kitchenPurifier(LocalDate(2026, 12, 19), Instant.parse("2026-12-19T03:00:00Z"))
        val device = sample.copy(modelCode = "CHP-7211N", managementType = ManagementType.VISIT, filters = sample.filters.take(2))
        val draft = serverSettingsDraft(device).withCatalog(models)
        assertEquals("코웨이", draft.model?.makerName)
        assertFalse(draft.isOtherModel(assertNotNull(draft.plannedModel)))
        assertTrue(draft.isOtherModel(assertNotNull(draft.catalogModelScan(models, "CP-7220N"))))
        assertEquals(emptyMap(), draft.setupInput("")?.newCycles)
        // The server leaves the cycles to the app when the type changes.
        val cycles = draft.copy(management = ManagementType.SELF).setupInput("")?.newCycles
        assertEquals(mapOf<String, Int?>(device.filters[0].id to 6, device.filters[1].id to 12), cycles)

        // Another code of the same model on the label is no other model.
        val variant = serverSettingsDraft(device.copy(modelCode = "CP-7220N")).withCatalog(models)
        assertFalse(variant.isOtherModel(assertNotNull(variant.catalogModelScan(models, "CHP-7220N"))))

        // A purifier with a model that is not in the catalog keeps its own code and filters.
        val unlisted = serverSettingsDraft(device.copy(modelCode = "ZZ-9")).withCatalog(models)
        assertEquals("ZZ-9", unlisted.catalogModelScan(models, "ZZ-9")?.code)
        assertTrue("제조사" to UNKNOWN_VALUE in unlisted.modelSummaryRows())
    }
}

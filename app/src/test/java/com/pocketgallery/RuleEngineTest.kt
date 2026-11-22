package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.db.entity.RuleEntity
import com.pocketgallery.data.model.StyleTag
import com.pocketgallery.data.rules.OcrStats
import com.pocketgallery.data.rules.RuleAction
import com.pocketgallery.data.rules.RuleCondition
import com.pocketgallery.data.rules.RuleEngine
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleEngineTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun photo(
        id: Long = 1,
        sizeKb: Long = 1000,
        dateTakenMs: Long = 1700000000000L, // 2023-11-14 ~22:13 UTC
        style: StyleTag = StyleTag.SCREENSHOTISH,
        relativePath: String = "Pictures/Screenshots",
    ) = PhotoEntity(
        id = id,
        bucketId = "9",
        bucketName = "Screenshots",
        relativePath = relativePath,
        displayName = "screenshot-$id.png",
        mime = "image/png",
        isVideo = false,
        width = 1080,
        height = 2400,
        sizeBytes = sizeKb * 1024,
        dateTakenMs = dateTakenMs,
        dateModifiedMs = dateTakenMs,
        styleTag = style.name,
    )

    private fun rule(
        id: Long,
        conditions: List<RuleCondition>,
        actions: List<RuleAction>,
        enabled: Boolean = true,
    ) = RuleEntity(
        id = id,
        name = "rule$id",
        sortOrder = id.toInt(),
        enabled = enabled,
        conditionsJson = RuleEngine.encodeConditions(conditions),
        actionsJson = RuleEngine.encodeActions(actions),
        createdAtMs = 0,
        updatedAtMs = 0,
    )

    @Test
    fun `json round-trips for conditions and actions`() {
        val conditions = listOf(
            RuleCondition(RuleCondition.Type.SIZE, maxKb = 300),
            RuleCondition(RuleCondition.Type.FOLDER, folder = "Screenshots"),
        )
        val actions = listOf(
            RuleAction(RuleAction.Type.COMPRESS, targetKb = 100),
            RuleAction(RuleAction.Type.ADD_TO_ALBUM, albumId = 7),
        )
        val decodedC = RuleEngine.decodeConditions(RuleEngine.encodeConditions(conditions))
        val decodedA = RuleEngine.decodeActions(RuleEngine.encodeActions(actions))
        assertEquals(conditions, decodedC)
        assertEquals(actions, decodedA)
    }

    @Test
    fun `all conditions must match (conjunction)`() {
        val r = rule(
            1,
            listOf(
                RuleCondition(RuleCondition.Type.SIZE, maxKb = 3000),
                RuleCondition(RuleCondition.Type.FOLDER, folder = "Screenshots"),
            ),
            listOf(RuleAction(RuleAction.Type.COMPRESS)),
        )
        val matching = RuleEngine.evaluate(
            photo(sizeKb = 2000),
            listOf(r),
            emptySet(),
            zone,
        )
        assertEquals(1, matching.size)
        val notMatching = RuleEngine.evaluate(
            photo(sizeKb = 5000),
            listOf(r),
            emptySet(),
            zone,
        )
        assertEquals(0, notMatching.size)
    }

    @Test
    fun `matching is cumulative across rules in display order`() {
        val compressRule = rule(
            1,
            listOf(RuleCondition(RuleCondition.Type.SIZE, maxKb = 5000)),
            listOf(RuleAction(RuleAction.Type.COMPRESS, targetKb = 100)),
        )
        val ocrRule = rule(
            2,
            listOf(RuleCondition(RuleCondition.Type.FOLDER, folder = "Screenshots")),
            listOf(RuleAction(RuleAction.Type.OCR)),
        )
        val plans = RuleEngine.evaluate(
            photo(),
            listOf(compressRule, ocrRule),
            emptySet(),
            zone,
        )
        assertEquals(
            listOf(RuleAction.Type.COMPRESS, RuleAction.Type.OCR),
            plans.map { it.type },
        )
    }

    @Test
    fun `disabled rules are ignored`() {
        val r = rule(
            1,
            listOf(RuleCondition(RuleCondition.Type.FOLDER, folder = "Screenshots")),
            listOf(RuleAction(RuleAction.Type.ARCHIVE)),
            enabled = false,
        )
        assertEquals(0, RuleEngine.evaluate(photo(), listOf(r), emptySet(), zone).size)
    }

    @Test
    fun `duplicate action intents collapse`() {
        val a = rule(
            1,
            emptyList(),
            listOf(RuleAction(RuleAction.Type.COMPRESS, targetKb = 100)),
        )
        val b = rule(
            2,
            emptyList(),
            listOf(RuleAction(RuleAction.Type.COMPRESS, targetKb = 200)),
        )
        val plans = RuleEngine.evaluate(photo(), listOf(a, b), emptySet(), zone)
        assertEquals(1, plans.size)
        assertEquals(100, plans[0].targetKb)
    }

    @Test
    fun `album condition matches membership`() {
        val r = rule(
            1,
            listOf(RuleCondition(RuleCondition.Type.ALBUM, albumId = 42)),
            listOf(RuleAction(RuleAction.Type.ARCHIVE)),
        )
        assertTrue(
            RuleEngine.evaluate(photo(), listOf(r), setOf(42L), zone)
                .any { it.type == RuleAction.Type.ARCHIVE },
        )
        assertFalse(
            RuleEngine.evaluate(photo(), listOf(r), setOf(7L), zone).isNotEmpty(),
        )
    }

    @Test
    fun `style and folder conditions match`() {
        val style = rule(
            1,
            listOf(RuleCondition(RuleCondition.Type.STYLE, style = StyleTag.SCREENSHOTISH)),
            listOf(RuleAction(RuleAction.Type.OCR)),
        )
        assertEquals(1, RuleEngine.evaluate(photo(), listOf(style), emptySet(), zone).size)

        val folder = rule(
            2,
            listOf(RuleCondition(RuleCondition.Type.FOLDER, folder = "screenshots")),
            listOf(RuleAction(RuleAction.Type.OCR)),
        )
        assertEquals(1, RuleEngine.evaluate(photo(), listOf(folder), emptySet(), zone).size)
    }

    @Test
    fun `date range uses date taken`() {
        val r = rule(
            1,
            listOf(
                RuleCondition(
                    RuleCondition.Type.DATE_RANGE,
                    fromMs = 1690000000000L,
                    toMs = 1710000000000L,
                ),
            ),
            listOf(RuleAction(RuleAction.Type.ARCHIVE)),
        )
        assertEquals(1, RuleEngine.evaluate(photo(), listOf(r), emptySet(), zone).size)
        val outside = rule(
            2,
            listOf(
                RuleCondition(
                    RuleCondition.Type.DATE_RANGE,
                    fromMs = 0,
                    toMs = 1600000000000L,
                ),
            ),
            listOf(RuleAction(RuleAction.Type.ARCHIVE)),
        )
        assertEquals(0, RuleEngine.evaluate(photo(), listOf(outside), emptySet(), zone).size)
    }

    @Test
    fun `ocr text condition matches text-heavy photos only`() {
        val rule = rule(
            1,
            listOf(RuleCondition(RuleCondition.Type.OCR_TEXT, minLines = 3)),
            listOf(RuleAction(RuleAction.Type.COMPRESS)),
        )
        // Scenery: no OCR text → kept as-is.
        assertEquals(
            0,
            RuleEngine.evaluate(photo(), listOf(rule), emptySet(), zone, OcrStats.EMPTY).size,
        )
        // Two short labels: below the line minimum.
        assertEquals(
            0,
            RuleEngine.evaluate(photo(), listOf(rule), emptySet(), zone, OcrStats(2, 80)).size,
        )
        // A screenshot/document with several lines → compressed.
        assertEquals(
            1,
            RuleEngine.evaluate(photo(), listOf(rule), emptySet(), zone, OcrStats(4, 120)).size,
        )
    }

    @Test
    fun `ocr text line and char thresholds are conjunctive`() {
        val rule = rule(
            1,
            listOf(RuleCondition(RuleCondition.Type.OCR_TEXT, minLines = 3, minChars = 100)),
            listOf(RuleAction(RuleAction.Type.COMPRESS)),
        )
        // Enough lines but too few characters.
        assertEquals(
            0,
            RuleEngine.evaluate(photo(), listOf(rule), emptySet(), zone, OcrStats(5, 40)).size,
        )
        // Enough characters but too few lines.
        assertEquals(
            0,
            RuleEngine.evaluate(photo(), listOf(rule), emptySet(), zone, OcrStats(1, 400)).size,
        )
        assertEquals(
            1,
            RuleEngine.evaluate(photo(), listOf(rule), emptySet(), zone, OcrStats(5, 400)).size,
        )
    }

    @Test
    fun `ocr text condition without a threshold never matches`() {
        val rule = rule(
            1,
            listOf(RuleCondition(RuleCondition.Type.OCR_TEXT)),
            listOf(RuleAction(RuleAction.Type.COMPRESS)),
        )
        assertEquals(
            0,
            RuleEngine.evaluate(photo(), listOf(rule), emptySet(), zone, OcrStats(99, 9999)).size,
        )
    }

    @Test
    fun `ocr text thresholds survive json round-trip`() {
        val condition = RuleCondition(
            RuleCondition.Type.OCR_TEXT,
            minLines = 2,
            minChars = 50,
        )
        val decoded = RuleEngine.decodeConditions(
            RuleEngine.encodeConditions(listOf(condition)),
        )
        assertEquals(listOf(condition), decoded)
    }

    @Test
    fun `projection folds actions`() {
        val p = RuleEngine.project(
            listOf(
                RuleAction(RuleAction.Type.OCR),
                RuleAction(RuleAction.Type.COMPRESS, targetKb = 80),
                RuleAction(RuleAction.Type.ADD_TO_ALBUM, albumId = 3),
                RuleAction(RuleAction.Type.ARCHIVE),
            ),
        )
        assertTrue(p.ocr)
        assertTrue(p.compress)
        assertEquals(80, p.compressKb)
        assertEquals(listOf(3L), p.addToAlbums)
        assertTrue(p.archive)

        // COMPRESS without an explicit target still compresses (global default).
        val globalTarget = RuleEngine.project(listOf(RuleAction(RuleAction.Type.COMPRESS)))
        assertTrue(globalTarget.compress)
        assertEquals(null, globalTarget.compressKb)
    }

    @Test
    fun `legacy DELETE actions are dropped instead of crashing old installs`() {
        // Gson maps an unknown enum name to null; a persisted DELETE action
        // must neither reach the UI nor execute after the feature is removed.
        val decoded = RuleEngine.decodeActions(
            """[{"type":"DELETE"},{"type":"ARCHIVE"},{"type":"NO_SUCH_ACTION"}]""",
        )
        assertEquals(listOf(RuleAction.Type.ARCHIVE), decoded.map { it.type })

        val rule = rule(
            id = 9,
            conditions = emptyList(),
            actions = listOf(RuleAction(RuleAction.Type.ARCHIVE)),
            enabled = true,
        ).copy(
            actionsJson = """[{"type":"DELETE"}]""",
        )
        assertEquals(0, RuleEngine.evaluate(photo(), listOf(rule), emptySet(), zone).size)
        assertEquals(false, RuleEngine.project(listOf(RuleAction(RuleAction.Type.DELETE))).archive)
    }

    @Test
    fun `malformed action json never throws`() {
        assertEquals(emptyList<RuleAction>(), RuleEngine.decodeActions("not json"))
        assertEquals(emptyList<RuleCondition>(), RuleEngine.decodeConditions("{}"))
    }

    @Test
    fun `persisted json uses stable field and enum names`() {
        val conditions = RuleEngine.encodeConditions(
            listOf(
                RuleCondition(RuleCondition.Type.DATE_MONTH, month = 10),
                RuleCondition(RuleCondition.Type.SIZE, minKb = 100, maxKb = 900),
            ),
        )
        assertTrue(conditions.contains("\"type\""))
        assertTrue(conditions.contains("DATE_MONTH"))
        assertTrue(conditions.contains("\"month\""))
        assertTrue(conditions.contains("\"minKb\""))

        val actions = RuleEngine.encodeActions(
            listOf(
                RuleAction(RuleAction.Type.COMPRESS, targetKb = 80),
            ),
        )
        assertTrue(actions.contains("\"targetKb\""))
        assertTrue(actions.contains("COMPRESS"))

        // Round-trip through the same path used by Room storage.
        val payload = RuleEngine.decodePayload(conditions, actions)
        assertEquals(RuleCondition.Type.DATE_MONTH, payload.conditions[0].type)
        assertEquals(80, payload.actions[0].targetKb)
    }
}

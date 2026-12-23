package ru.ritg.assessmentritg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ritg.assessmentritg.data.model.AttemptSnapshotCodec
import ru.ritg.assessmentritg.data.model.SnapshotPoint

class AttemptSnapshotTest {

    @Test
    fun `snapshot is encoded and decoded without losing points`() {
        val points = listOf(
            SnapshotPoint(position = 1, text = "Первый пункт", quote = "цитата", weight = 1.0),
            SnapshotPoint(position = 2, text = "Второй пункт", quote = "", weight = 0.5)
        )

        val decoded = AttemptSnapshotCodec.decode(AttemptSnapshotCodec.encode(points))

        assertEquals(points, decoded)
    }

    @Test
    fun `empty and broken snapshots are handled`() {
        assertEquals(emptyList<SnapshotPoint>(), AttemptSnapshotCodec.decode(null))
        assertEquals(emptyList<SnapshotPoint>(), AttemptSnapshotCodec.decode(""))
        assertEquals(emptyList<SnapshotPoint>(), AttemptSnapshotCodec.decode("not-json"))
        assertEquals("[]", AttemptSnapshotCodec.encode(emptyList()))
    }

    @Test
    fun `unknown fields do not break decoding`() {
        val raw = """[{"position":1,"text":"Пункт","quote":"q","weight":1.0,"extra":true}]"""

        val decoded = AttemptSnapshotCodec.decode(raw)

        assertTrue(decoded.single().text == "Пункт")
    }
}

package io.github.lighttable.ui.format

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** 写真の読み上げの名前（MASTER 8：撮影日時とファイル名。棚卸し G-12。撮影日時は画面と同じ撮った所の日時。H-17） */
class PhotoLabelTest {

    private val format = DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm", Locale.ROOT)

    @Test
    fun 撮影日時とファイル名() {
        assertEquals("2026.10.26 23:30 L1000123.JPG", photoLabel("L1000123.JPG", LocalDateTime.of(2026, 10, 26, 23, 30), format))
    }

    @Test
    fun 撮影日時がなければファイル名だけ() {
        assertEquals("L1000123.JPG", photoLabel("L1000123.JPG", null, format))
    }
}

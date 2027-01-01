package io.github.lighttable.image

import io.github.lighttable.exif.FileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** サムネイルのディスクキャッシュの名前（棚卸し E-12） */
class ThumbCacheKeyTest {

    private val uri = "content://media/external_primary/images/media/42"

    @Test
    fun 更新日時が同じでも大きさが違えば別のサムネイルにする() {
        // 位置を書くなどで中身が替わっても、更新日時（秒）が変わらないことがある。前は前の絵のまま残った
        assertNotEquals(ThumbCache.cacheName(uri, FileKind.JPEG, 1_000L, 5_000L), ThumbCache.cacheName(uri, FileKind.JPEG, 1_000L, 4_990L))
    }

    @Test
    fun 同じファイルなら同じ名前() {
        assertEquals(ThumbCache.cacheName(uri, FileKind.RAW, 1_000L, 5_000L), ThumbCache.cacheName(uri, FileKind.RAW, 1_000L, 5_000L))
        assertNotEquals(ThumbCache.cacheName(uri, FileKind.RAW, 1_000L, 5_000L), ThumbCache.cacheName(uri, FileKind.RAW, 2_000L, 5_000L))
    }
}

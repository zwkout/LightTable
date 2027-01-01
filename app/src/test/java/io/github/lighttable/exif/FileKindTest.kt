package io.github.lighttable.exif

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileKindTest {

    @Test
    fun 拡張子で種類を決める() {
        assertEquals(FileKind.JPEG, FileKind.of("L1004120.JPG"))
        assertEquals(FileKind.HEIF, FileKind.of("DSCF0001.HIF"))
        assertEquals(FileKind.RAW, FileKind.of("L1004120.DNG"))
        assertEquals(FileKind.RAW, FileKind.of("IMG_0001.CR3"))
        assertEquals(FileKind.VIDEO, FileKind.of("C0001.MP4"))
        assertEquals(FileKind.OTHER, FileKind.of("README.TXT"))
    }

    @Test
    fun 拡張子が分からなければ_MIME_で決める() {
        assertEquals(FileKind.RAW, FileKind.of("photo", "image/x-adobe-dng"))
        assertEquals(FileKind.VIDEO, FileKind.of("clip", "video/mp4"))
    }

    @Test
    fun MediaStore_で取り込めるか() {
        assertTrue(FileKind.isMediaStoreImportable("L1004120.DNG"))
        assertTrue(FileKind.isMediaStoreImportable("DSCF0001.RAF"))
        assertTrue(FileKind.isMediaStoreImportable("C0001.MP4"))
        assertFalse(FileKind.isMediaStoreImportable("IMG_0001.CR3"))
        assertFalse(FileKind.isMediaStoreImportable("L1000001.RWL"))
        assertFalse(FileKind.isMediaStoreImportable("README.TXT"))
    }
}

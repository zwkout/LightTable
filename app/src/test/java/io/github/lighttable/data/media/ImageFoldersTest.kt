package io.github.lighttable.data.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 写真を入れられる場所（DCIM・Pictures の中）か（F-3。C-6 と同じ判定） */
class ImageFoldersTest {

    @Test
    fun DCIM_と_Pictures_の中は入れられる() {
        assertTrue(ImageFolders.accepts("DCIM/Camera/"))
        assertTrue(ImageFolders.accepts("Pictures/Film Scans/"))
        assertTrue(ImageFolders.accepts("dcim/M262"))
        assertTrue(ImageFolders.accepts("PICTURES/a/b/"))
    }

    @Test
    fun ほかの場所は入れられない() {
        assertFalse(ImageFolders.accepts("Download/LtC6/"))
        assertFalse(ImageFolders.accepts("Documents/a/b/"))
        assertFalse(ImageFolders.accepts("DCIMx/x/"))
        assertFalse(ImageFolders.accepts(""))
    }
}

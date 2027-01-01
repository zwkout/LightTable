package io.github.lighttable.edit

import org.junit.Assert.assertEquals
import org.junit.Test

/** 編集の書き出し先のフォルダ（C-6） */
class EditDestinationTest {

    @Test
    fun DCIM_と_Pictures_の中は元と同じフォルダ() {
        assertEquals("DCIM/Camera/", EditDestination.folderFor("DCIM/Camera/"))
        assertEquals("DCIM/", EditDestination.folderFor("DCIM/"))
        assertEquals("Pictures/Lightroom/", EditDestination.folderFor("Pictures/Lightroom/"))
        assertEquals("Pictures/a/b/", EditDestination.folderFor("Pictures/a/b/"))
    }

    @Test
    fun 大文字小文字の違う_DCIM_と_Pictures_も中とみなす() {
        assertEquals("dcim/Camera/", EditDestination.folderFor("dcim/Camera/"))
        assertEquals("PICTURES/x/", EditDestination.folderFor("PICTURES/x/"))
    }

    @Test
    fun 外のフォルダは先頭のディレクトリを_Pictures_に替える() {
        assertEquals("Pictures/LtC6/", EditDestination.folderFor("Download/LtC6/"))
        assertEquals("Pictures/a/b/", EditDestination.folderFor("Documents/a/b/"))
        assertEquals("Pictures/Screenshots/", EditDestination.folderFor("Movies/Screenshots/"))
    }

    @Test
    fun 先頭のディレクトリの直下は_Pictures_の同じ名前のフォルダ() {
        assertEquals("Pictures/Download/", EditDestination.folderFor("Download/"))
    }

    @Test
    fun 末尾の_slash_がなくても_slash_で終わる() {
        assertEquals("Pictures/LtC6/", EditDestination.folderFor("Download/LtC6"))
        assertEquals("Pictures/Download/", EditDestination.folderFor("Download"))
        assertEquals("DCIM/Camera/", EditDestination.folderFor("DCIM/Camera"))
    }

    @Test
    fun いちばん上の写真は_Pictures_の直下() {
        assertEquals("Pictures/", EditDestination.folderFor(""))
    }

    @Test
    fun DCIM_で始まる別の名前は外とみなす() {
        assertEquals("Pictures/x/", EditDestination.folderFor("DCIMx/x/"))
    }
}

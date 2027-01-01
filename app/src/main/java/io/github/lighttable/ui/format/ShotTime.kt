package io.github.lighttable.ui.format

import io.github.lighttable.data.db.PhotoEntity
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * 写真の撮った所の日時（G-4。2026-12-07 に利用者が決めた）。一覧の日付の見出し、ギャラリーの日付の区切り・時刻・期間、
 * ビューアの撮影日時、写真の読み上げ（G-12・H-17）、インポートの日付の区切りと全画面表示の日時（G-18）が、どれもこれを使う（端末の時刻帯で読むと、時差のある写真で食い違うため）。
 * - Exif の時計の日時（takenClock）があればそれ。時差があってもなくても、カメラの時計に出ていた日時で、端末の時刻帯によらない
 * - なければ撮影日時を、時差があればその時差で、なければ zone（端末の時刻帯）で読む（動画、Exif を読めない写真）
 * 撮影日時の分からない写真は null（日付の見出しにも時刻にも出さない。SPEC 4.3・4.4）
 */
fun PhotoEntity.shotLocalTime(zone: ZoneId = ZoneId.systemDefault()): LocalDateTime? = shotLocalTime(takenAt, takenClock, takenOffsetMinutes, zone)

/**
 * 撮った所の日時（[PhotoEntity.shotLocalTime] の中身）。takenAt は撮影日時（UTC のミリ秒）、takenClock は Exif の時計の日時、
 * offsetMinutes は時差。インポートの日付の区切りと全画面表示の日時も、これで出す（G-18）
 */
fun shotLocalTime(takenAt: Long?, takenClock: Long?, offsetMinutes: Int?, zone: ZoneId = ZoneId.systemDefault()): LocalDateTime? {
    val at = takenAt ?: return null
    takenClock?.let { return LocalDateTime.ofEpochSecond(Math.floorDiv(it, 1000L), 0, ZoneOffset.UTC) }
    val instant = Instant.ofEpochMilli(at)
    return offsetMinutes?.let { instant.atOffset(ZoneOffset.ofTotalSeconds(it * 60)).toLocalDateTime() }
        ?: instant.atZone(zone).toLocalDateTime()
}

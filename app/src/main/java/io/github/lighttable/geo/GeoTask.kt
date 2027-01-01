package io.github.lighttable.geo

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 位置を書く仕事の中身（写真ごとの位置と、書くファイル）。画面で照合して決め、前面の仕事（GeoWorker）に渡す（E-1）。
 * WorkManager の入力は 10 KB までなので、ファイルに書いて、その場所を渡す。Android に依らない。
 *
 * 書き方（1 行に 1 つ）：1 行目は印 [MAGIC]。写真ごとに「P 緯度 経度」、続けてそのファイルごとに「F 撮影時刻（なければ -） URI 名前」。
 * URI と名前は URL の形に符号化する（空白・改行を含まないように）
 */
data class GeoTask(val items: List<Item>) {

    /** 写真 1 枚（ショットの全ファイル）に書く位置 */
    data class Item(val lat: Double, val lon: Double, val files: List<File>)

    /** 書くファイル。uri は MediaStore の URI の文字列 */
    data class File(val uri: String, val fileName: String, val takenAt: Long?)

    fun encode(): String = buildString {
        append(MAGIC).append('\n')
        for (item in items) {
            append("P ").append(item.lat).append(' ').append(item.lon).append('\n')
            for (f in item.files) {
                append("F ").append(f.takenAt?.toString() ?: "-").append(' ').append(enc(f.uri)).append(' ').append(enc(f.fileName)).append('\n')
            }
        }
    }

    companion object {
        private const val MAGIC = "LT-GEO 1"

        /** 読む。形が違えば null */
        fun decode(text: String): GeoTask? {
            val lines = text.split('\n').filter { it.isNotEmpty() }
            if (lines.firstOrNull() != MAGIC) return null
            val items = ArrayList<Item>()
            var lat = 0.0
            var lon = 0.0
            var files: ArrayList<File>? = null
            for (line in lines.drop(1)) {
                val parts = line.split(' ')
                when (parts[0]) {
                    "P" -> {
                        if (parts.size != 3) return null
                        files?.let { items += Item(lat, lon, it) }
                        lat = parts[1].toDoubleOrNull() ?: return null
                        lon = parts[2].toDoubleOrNull() ?: return null
                        files = ArrayList()
                    }
                    "F" -> {
                        val into = files ?: return null
                        if (parts.size != 4) return null
                        val takenAt = if (parts[1] == "-") null else parts[1].toLongOrNull() ?: return null
                        into += File(dec(parts[2]), dec(parts[3]), takenAt)
                    }
                    else -> return null
                }
            }
            files?.let { items += Item(lat, lon, it) }
            return GeoTask(items)
        }

        private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)
        private fun dec(s: String) = URLDecoder.decode(s, Charsets.UTF_8)
    }
}

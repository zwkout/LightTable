package io.github.lighttable.exif

/**
 * Exif の向き（Orientation、1〜8）を、表示するときに回す角度（0・90・180・270）にする。Android に依らない。
 * 索引（写真の縦横）と、RAW のサムネイル・ビューア（プレビューを回す）が同じ値を使う（棚卸し E-16。前は 3 通りの読み方があり、
 * 反転を含む RAW では、索引は向きなし、サムネイルは回すとなって食い違っていた）。
 * 反転を含む 2・4・5・7 は、回す角度だけを使う（反転はしない。androidx の ExifInterface.rotationDegrees と同じ）。ない値・不正な値は null
 */
object ExifOrientation {
    fun degrees(value: Int?): Int? = when (value) {
        1, 2 -> 0
        3, 4 -> 180
        6, 7 -> 90
        5, 8 -> 270
        else -> null
    }
}

package io.github.lighttable.geo

/**
 * 範囲に入るか（テスト用）。写真一覧の「場所」の並び（PhotoQuery.Place の SQL）と同じく、境目を含む。
 * 本体は SQL で絞るので使わない（棚卸し E-15）
 */
fun PlaceBounds.contains(lat: Double, lon: Double): Boolean = lat in south..north && lon in west..east

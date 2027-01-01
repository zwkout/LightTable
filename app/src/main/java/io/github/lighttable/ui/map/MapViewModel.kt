package io.github.lighttable.ui.map

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.lighttable.AppContainer
import io.github.lighttable.data.db.PhotoEntity
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * 見ていた地図の範囲。アプリのプロセスがあるあいだ覚える（SPEC 8.7。ライブラリの画面を作り直しても、次に開いたときに戻す）。
 * 指で動かすまでは、写真が届くたびに、ぜんぶが入る範囲へ合わせ直す（touched）
 */
internal object MapMemory {
    @Volatile var camera: MapTarget? = null

    /** 指で地図を動かしたか。動かすまでは、写真が増えるたびに、ぜんぶが入る範囲へ合わせ直す */
    @Volatile var touched: Boolean = false
}

/** 地図のタブ（SPEC 8.7） */
class MapViewModel(c: AppContainer) : ViewModel() {

    /** 位置のある静止画（組は代表だけ）。新しい順。読み込み中は null */
    val photos: StateFlow<List<PhotoEntity>?> = c.photos.observeMapped()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * 描いたしるしの絵。キーは iconKey（表紙の写真・その版・枚数）。読み終えたものから入り、地図はそれを待って置く。
     * タブを行き来しても描き直さないよう、ここに持つ
     */
    val icons: SnapshotStateMap<String, Bitmap> = mutableStateMapOf()

    /** 持ちすぎないよう、今のしるしで使わない絵を捨てる */
    fun trimIcons(keep: Set<String>) {
        if (icons.size <= MAX_ICONS) return
        icons.keys.filter { it !in keep }.forEach { icons.remove(it) }
    }

    companion object {
        /** しるしの絵を持っておく数の目安（1 枚 150px 四方ほど） */
        const val MAX_ICONS = 400

        fun iconKey(cover: PhotoEntity, count: Int): String = "${cover.id}:${cover.dateModified}:$count"
    }
}

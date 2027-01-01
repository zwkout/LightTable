package io.github.lighttable.importer.sd

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 接続中の SD カード（USB カードリーダーを含む） */
data class SdCard(
    /** ボリュームの UUID（カードを替えると変わる） */
    val uuid: String,
    /** 端末が付けた名前。カードのボリュームラベル（例：LEICA M）のことが多い */
    val label: String,
    val volume: StorageVolume,
)

/**
 * SD の抜き差しを見張る（docs/spike-m1.md）。StorageVolumeCallback は同じ通知を 2 回送ってくるので、
 * 毎回ボリュームの一覧を読み直し、内容が変わったときだけ流す。
 */
class SdVolumeWatcher(private val context: Context) {
    private val storage = context.getSystemService(StorageManager::class.java)
    private val _cards = MutableStateFlow(read())
    val cards: StateFlow<List<SdCard>> = _cards.asStateFlow()

    private val callback = object : StorageManager.StorageVolumeCallback() {
        override fun onStateChanged(volume: StorageVolume) = refresh()
    }

    fun start() {
        storage.registerStorageVolumeCallback(context.mainExecutor, callback)
    }

    /** 画面を開いたときにも読み直す（通知を取りこぼした場合のため） */
    fun refresh() {
        val now = read()
        if (now.map { it.uuid } != _cards.value.map { it.uuid }) _cards.value = now
    }

    private fun read(): List<SdCard> = storage.storageVolumes
        .filter { it.isSdCard() }
        .map { SdCard(it.uuid!!, it.getDescription(context), it) }
}

/**
 * SD カード（USB カードリーダーを含む）とみなすボリューム：内部ストレージでなく、取り外せて、読める状態で、UUID があるもの。
 * インポートが読むカード（SdVolumeWatcher）と、接続の通知を出すカード（SdConnectNotifier）で同じ条件を使う
 */
internal fun StorageVolume.isSdCard(): Boolean = !isPrimary && isRemovable && state == Environment.MEDIA_MOUNTED && uuid != null

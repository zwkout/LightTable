package io.github.lighttable.data.media

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 索引の作成の状態（画面に出す） */
sealed interface IndexState {
    data object Idle : IndexState
    data object Syncing : IndexState
    data class ReadingExif(val done: Int) : IndexState
}

/**
 * 索引の更新をまとめて走らせる。MediaStore の変化と、画面からの依頼を受け、少し待ってから 1 回だけ動く。
 * アプリが裏にいるあいだの依頼は貯めておき、前に出たときに 1 回だけ走らせる（端末のどこかで写真が 1 枚増えるたびに、
 * 登録したアルバムを全部読み直さないように。SPEC 3.3）。写真の権限がないときは何もしない。
 */
class IndexScheduler(
    private val context: Context,
    private val indexer: MediaIndexer,
    private val scope: CoroutineScope,
    /** 索引の更新が終わるたびに呼ぶ（ロゴのウィジェットを選び直す。AppContainer） */
    private val onIndexed: suspend () -> Unit = {},
) {
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val gate = ForegroundGate { requests.trySend(Unit) }
    private val _state = MutableStateFlow<IndexState>(IndexState.Idle)
    val state: StateFlow<IndexState> = _state.asStateFlow()

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = request()
    }

    fun start() {
        context.contentResolver.registerContentObserver(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), true, observer)
        scope.launch {
            for (r in requests) {
                delay(DEBOUNCE_MS)
                if (!hasMediaPermission()) continue
                runCatching {
                    _state.value = IndexState.Syncing
                    val report = indexer.sync()
                    Log.i(TAG, "索引：$report")
                    _state.value = IndexState.ReadingExif(0)
                    val read = indexer.readExif { _state.value = IndexState.ReadingExif(it) }
                    if (read > 0) Log.i(TAG, "Exif：$read 枚")
                    onIndexed()
                }.onFailure { Log.w(TAG, "索引の更新に失敗", it) }
                _state.value = IndexState.Idle
            }
        }
    }

    /** 索引の更新を頼む。アプリが裏にいれば、前に出るまで待つ */
    fun request() = gate.request()

    /** アプリが前に出た・裏に回った（AppForeground から） */
    fun setForeground(foreground: Boolean) = gate.setForeground(foreground)

    /**
     * 索引を作ってよいか。「選んだ写真だけ許可」のときは作らない。
     * 見えない写真を「消えた」とみなして、30 日後にタグごと消してしまうのを防ぐため。
     * MediaIndexer.sync も同じ確認をする（取り込みや移す操作から直接呼ばれるため）。ここでは Exif の読み込みも止める
     */
    fun hasMediaPermission(): Boolean = MediaPermission.access(context) == MediaAccess.Full

    private companion object {
        const val TAG = "LtIndex"
        const val DEBOUNCE_MS = 500L
    }
}

/** アプリが裏にいるあいだの依頼を貯めておき、前に出たときに 1 回だけ渡す */
internal class ForegroundGate(private val send: () -> Unit) {
    private var foreground = false
    private var held = false

    @Synchronized
    fun request() {
        if (foreground) send() else held = true
    }

    @Synchronized
    fun setForeground(value: Boolean) {
        foreground = value
        if (value && held) {
            held = false
            send()
        }
    }
}

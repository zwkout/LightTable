package io.github.lighttable.ui.album

import androidx.work.WorkInfo
import io.github.lighttable.geo.GeoWorker
import io.github.lighttable.ui.components.GeoSheetState

/** 位置を書く前面の仕事（GeoWorker）の様子。シートの出し方を決める（E-1） */
sealed interface GeoRunState {
    /** 始まるのを待っている */
    data object Waiting : GeoRunState

    /** 書いている（done 枚目を書き始めた） */
    data class Running(val done: Int, val total: Int) : GeoRunState

    /** 書き終えた（written 枚に書いた） */
    data class Finished(val written: Int) : GeoRunState

    /** 止まった（中止、中身を読めない） */
    data object Stopped : GeoRunState

    companion object {
        fun of(info: WorkInfo?): GeoRunState = when (info?.state) {
            WorkInfo.State.RUNNING -> {
                val total = info.progress.getInt(GeoWorker.KEY_TOTAL, -1)
                if (total < 0) Waiting else Running(info.progress.getInt(GeoWorker.KEY_DONE, 0), total)
            }
            WorkInfo.State.SUCCEEDED -> Finished(info.outputData.getInt(GeoWorker.KEY_WRITTEN, 0))
            WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> Stopped
            else -> Waiting
        }
    }
}

/**
 * 仕事の様子が変わったときのシート。書いているあいだ（Working）だけ変える。シートを閉じたあと（中止）と、書き終えたあとは変えない。
 * 止まったら（中身を読めないなど）、ファイルを選ぶところへ戻す（もう一度選べるように）
 */
internal fun geoSheetAfter(sheet: GeoSheetState?, run: GeoRunState): GeoSheetState? {
    if (sheet !is GeoSheetState.Working) return sheet
    return when (run) {
        GeoRunState.Waiting -> sheet
        is GeoRunState.Running -> GeoSheetState.Working(run.done, run.total)
        is GeoRunState.Finished -> GeoSheetState.Done
        GeoRunState.Stopped -> GeoSheetState.Choose()
    }
}

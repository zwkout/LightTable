package io.github.lighttable.importer.sd

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 取り込み元。SD カード（ボリューム）か、デバッグビルドで選んだ任意のフォルダ */
data class ImportSource(
    /** import_history の volumeId。SD はボリュームの UUID、任意のフォルダは "folder:<document id>" */
    val id: String,
    /** 画面に出す名前（ボリュームラベルなど） */
    val label: String,
    /** SAF のツリー URI（永続の読み取り権限を持っている） */
    val tree: Uri,
) {
    /** SD カードか（任意のフォルダでないか） */
    val isCard: Boolean get() = !id.startsWith(FOLDER_PREFIX)

    companion object {
        const val FOLDER_PREFIX = "folder:"
    }
}

/**
 * SD の読み取り権限（SAF のツリー）を、カードごとに覚えておく（docs/spike-m1.md）。
 * - カードのルートは選べないので、DCIM を初期位置にして選んでもらう
 * - 権限は抜き差ししても残る。カードを替えると UUID が変わるので、選び直してもらう
 * - 権限を失ったツリーを走査しても 0 件が返るだけなので、使う前に読めるか確かめる（sourceFor で許可、canRead で中身）
 */
class SdAccess(private val context: Context) {
    private val resolver = context.contentResolver
    private val prefs = context.getSharedPreferences("sd_trees", Context.MODE_PRIVATE)
    /** 端末が付けていたカードの名前（UUID → 名前）。抜いたあとも設定の一覧で名前を出すため */
    private val labels = context.getSharedPreferences("sd_labels", Context.MODE_PRIVATE)
    /** 利用者が付けた名前（UUID → 名前）。設定の一覧の長押しで変える */
    private val names = context.getSharedPreferences("sd_names", Context.MODE_PRIVATE)
    private val _remembered = MutableStateFlow(readRemembered())
    private val _names = MutableStateFlow(readNames())

    /** 読む許可を覚えているカードの UUID */
    val remembered: StateFlow<Set<String>> = _remembered.asStateFlow()

    /** 利用者が付けた名前（UUID → 名前） */
    val customNames: StateFlow<Map<String, String>> = _names.asStateFlow()

    /** 端末が付けていたカードの名前。なければ null */
    fun labelOf(uuid: String): String? = labels.getString(uuid, null)

    /** 利用者が付ける名前。空なら外して、自動の名前に戻す */
    fun setName(uuid: String, name: String) {
        val trimmed = name.trim()
        names.edit { if (trimmed.isEmpty()) remove(uuid) else putString(uuid, trimmed) }
        _names.value = readNames()
    }

    /** そのカードの、読む許可が残っているツリー。登録も許可もなければ null（選んでもらう）。いま読めるかは canRead で確かめる */
    fun sourceFor(card: SdCard): ImportSource? {
        val uri = prefs.getString(card.uuid, null)?.let(Uri::parse) ?: return null
        saveLabel(card)
        val granted = resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        return if (granted) ImportSource(card.uuid, card.label, uri) else null
    }

    /** そのカードの DCIM を初期位置にして、フォルダを選ばせる Intent */
    fun pickIntent(card: SdCard): Intent = card.volume.createOpenDocumentTreeIntent().apply {
        putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, "${card.uuid}:DCIM"))
    }

    /**
     * 選ばれたツリーを覚える。違うカードのフォルダが選ばれたら null。
     * 前に覚えていた同じカードのツリーは手放し、権限の数が増え続けないようにする。
     */
    fun remember(card: SdCard, tree: Uri): ImportSource? {
        val docId = DocumentsContract.getTreeDocumentId(tree)
        if (!docId.startsWith("${card.uuid}:")) return null
        take(tree)
        prefs.getString(card.uuid, null)?.let { old -> if (old != tree.toString()) release(Uri.parse(old)) }
        prefs.edit { putString(card.uuid, tree.toString()) }
        saveLabel(card)
        trim()
        publish()
        return ImportSource(card.uuid, card.label, tree)
    }

    /** デバッグビルド：SD の代わりに、任意のフォルダを取り込み元にする（エミュレータでの確認用） */
    fun rememberFolder(tree: Uri): ImportSource {
        take(tree)
        val docId = DocumentsContract.getTreeDocumentId(tree)
        return ImportSource("${ImportSource.FOLDER_PREFIX}$docId", docId.substringAfter(':').ifEmpty { docId }, tree)
    }

    private fun saveLabel(card: SdCard) {
        if (labels.getString(card.uuid, null) != card.label) labels.edit { putString(card.uuid, card.label) }
    }

    private fun publish() {
        _remembered.value = readRemembered()
    }

    private fun readRemembered(): Set<String> = prefs.all.filterValues { it is String }.keys.toSet()

    private fun readNames(): Map<String, String> = names.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    private fun take(tree: Uri) = resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)

    private fun release(tree: Uri) {
        runCatching { resolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /** 古いカードの権限は、新しい順に MAX_CARDS 枚分だけ残す */
    private fun trim() {
        val kept = prefs.all.values.filterIsInstance<String>().toSet()
        val grants = resolver.persistedUriPermissions.sortedByDescending { it.persistedTime }
        grants.filter { it.uri.toString() in kept }.drop(MAX_CARDS).forEach { g ->
            release(g.uri)
            prefs.edit { prefs.all.filterValues { it == g.uri.toString() }.keys.forEach(::remove) }
        }
    }

    /**
     * いま読めるか。カードを挿した直後は、許可が残っていても、端末の側（SAF の提供元）がカードに気づく前だと失敗する（K-19）。
     * 端末に問い合わせるので、メインスレッドから呼ばない
     */
    fun canRead(source: ImportSource): Boolean = runCatching {
        val tree = source.tree
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { true } ?: false
    }.getOrDefault(false)

    private companion object {
        const val MAX_CARDS = 20
    }
}

/** 端末のストレージ（内部ストレージと SD カード）の SAF の提供元 */
internal const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

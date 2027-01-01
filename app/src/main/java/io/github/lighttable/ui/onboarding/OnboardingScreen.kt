package io.github.lighttable.ui.onboarding

import io.github.lighttable.ui.theme.readingWidth
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.lighttable.R
import io.github.lighttable.data.media.MediaAccess
import io.github.lighttable.data.media.MediaPermission
import io.github.lighttable.ui.appContainer
import io.github.lighttable.ui.components.LtPrimaryButton
import io.github.lighttable.ui.theme.LightTableTheme
import io.github.lighttable.ui.theme.LtTheme

/**
 * 初回起動：写真の権限を求める。上半分はベタ焼きの絵、下に短い説明と「許可する」。
 * 説明は Google Play の方針（なぜ要るかを先に伝える）を満たす最小限にする。許可されたら onGranted。
 * 選んだ写真だけの許可（Android 14 以降）でも先へ進め、ライブラリのお知らせで「すべて許可」を求める（SPEC 4.1。J-17）。
 * onGranted の all は、すべて許可されたか（続けて表示するフォルダを選んでもらう）
 */
@Composable
fun OnboardingScreen(onGranted: (all: Boolean) -> Unit) {
    val context = LocalContext.current
    val settings = appContainer().settings
    var access by remember { mutableStateOf(MediaPermission.access(context)) }
    var asked by remember { mutableIntStateOf(0) }
    // 2 回断られると、Android はもうダイアログを出さない。そのときは設定へ案内する（前の起動で断られていても。J-6）
    var deniedForGood by remember { mutableStateOf(mediaDeniedForGood(context, settings, 0)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = MediaPermission.access(context)
        asked++
        deniedForGood = mediaDeniedForGood(context, settings, asked)
        proceed(onboardingNext(access), onGranted)
    }
    // 設定から戻ってきたときに、もう一度確かめる
    LifecycleResumeEffect(Unit) {
        access = MediaPermission.access(context)
        deniedForGood = mediaDeniedForGood(context, settings, asked)
        proceed(onboardingNext(access), onGranted)
        onPauseOrDispose { }
    }
    OnboardingContent(
        deniedForGood = deniedForGood,
        onAllow = { launcher.launch(MediaPermission.request) },
        onOpenSettings = { openAppSettings(context) },
    )
}

@Composable
private fun OnboardingContent(deniedForGood: Boolean, onAllow: () -> Unit, onOpenSettings: () -> Unit) {
    val colors = LtTheme.colors
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.padding(start = LtTheme.dimens.listGutter, top = LOGO_TOP), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_logo), null, Modifier.size(LtTheme.dimens.icon), tint = colors.ink)
            Spacer(Modifier.size(LOGO_GAP))
            Text(stringResource(R.string.app_name), style = LtTheme.typography.logo, color = colors.ink)
        }
        // 大画面では、絵から下を幅 640 までにして中央に置く（ロゴは左上のまま。SPEC 4.10）
        Column(Modifier.weight(1f).readingWidth()) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = SHEET_SIDE), contentAlignment = Alignment.Center) {
            ContactSheet(Modifier.fillMaxWidth())
        }
        Column(Modifier.padding(horizontal = LtTheme.dimens.listGutter)) {
            Text(
                stringResource(R.string.onboarding_title),
                Modifier.semantics { heading() },
                style = LtTheme.typography.screenTitle,
                color = colors.ink,
            )
            // 設定へ案内するときは題名だけにする（2026-12-29 に利用者が決めた）
            if (!deniedForGood) {
                Text(
                    stringResource(R.string.onboarding_body),
                    Modifier.padding(top = TITLE_TO_BODY),
                    style = LtTheme.typography.body,
                    color = colors.inkMuted,
                )
            }
        }
        val (label, action) = when {
            deniedForGood -> stringResource(R.string.onboarding_open_settings) to onOpenSettings
            else -> stringResource(R.string.onboarding_allow) to onAllow
        }
        // まわりの余白（左右と下）も押せるようにする（見た目は変わらない）
        LtPrimaryButton(
            label,
            action,
            Modifier.fillMaxWidth().padding(start = LtTheme.dimens.cardGutter, end = LtTheme.dimens.cardGutter, top = BUTTON_TOP, bottom = BUTTON_BOTTOM),
            touchExtra = PaddingValues(start = LtTheme.dimens.cardGutter, end = LtTheme.dimens.cardGutter, bottom = BUTTON_BOTTOM),
        )
        }
    }
}

@Preview(widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun OnboardingPreview() = LightTableTheme {
    OnboardingContent(deniedForGood = false, onAllow = {}, onOpenSettings = {})
}

/** 初回の説明のあと：留まる、ライブラリへ進む、ライブラリへ進んで表示するフォルダを選んでもらう */
internal enum class OnboardingNext { Stay, Library, LibraryAndFolders }

/**
 * 初回の説明から先へ進むか。選んだ写真だけの許可でもライブラリへ進む（ライブラリのお知らせで「すべて許可」を求める。SPEC 4.1。J-17）。
 * フォルダを選んでもらうのは、すべて許可されたときだけ（一部の許可では、見えるフォルダが選んだ写真のあるものだけになるため）
 */
internal fun onboardingNext(access: MediaAccess): OnboardingNext = when (access) {
    MediaAccess.Full -> OnboardingNext.LibraryAndFolders
    MediaAccess.Partial -> OnboardingNext.Library
    MediaAccess.Denied -> OnboardingNext.Stay
}

private fun proceed(next: OnboardingNext, onGranted: (all: Boolean) -> Unit) {
    if (next != OnboardingNext.Stay) onGranted(next == OnboardingNext.LibraryAndFolders)
}

/** ロゴの行の上の余白と、ロゴと名前の間（J-11） */
private val LOGO_TOP = 20.dp
private val LOGO_GAP = 10.dp

/** ベタ焼きの絵の左右の余白 */
private val SHEET_SIDE = 40.dp

/** 見出しと説明の間 */
private val TITLE_TO_BODY = 8.dp

/** 「許可する」の上と下の余白 */
private val BUTTON_TOP = 28.dp
private val BUTTON_BOTTOM = 20.dp

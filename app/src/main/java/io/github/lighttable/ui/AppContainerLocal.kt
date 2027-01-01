package io.github.lighttable.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import io.github.lighttable.AppContainer
import io.github.lighttable.LightTableApp

/** 画面から AppContainer を取る（ViewModel を作るときに使う） */
@Composable
fun appContainer(): AppContainer = (LocalContext.current.applicationContext as LightTableApp).container

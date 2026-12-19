package com.anuar.docfix

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.blur
import androidx.compose.ui.unit.dp
import com.anuar.docfix.ui.components.AppShell
import androidx.core.content.IntentCompat
import com.anuar.docfix.ui.HomeScreen
import com.anuar.docfix.ui.SettingsScreen
import com.anuar.docfix.ui.components.FuturisticBackground
import com.anuar.docfix.ui.components.UpdateDialogs
import com.anuar.docfix.ui.doc.DocRepairScreen
import com.anuar.docfix.ui.image.ImageRepairScreen
import com.anuar.docfix.ui.theme.DocFixTheme

enum class Screen { HOME, DOC, IMAGE, SETTINGS }

class MainActivity : ComponentActivity() {

    private val screenState = mutableStateOf(Screen.HOME)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            DocFixTheme {
                var screen by screenState
                BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }
                FuturisticBackground {
                    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                        AppShell(screen, onNavigate = { screen = it }) {
                            // Peralihan skrin: pudar + zum kecil + kabur → jelas
                            AnimatedContent(
                                targetState = screen,
                                transitionSpec = {
                                    (fadeIn(tween(420)) + scaleIn(tween(420), initialScale = 0.985f)) togetherWith
                                        fadeOut(tween(200))
                                },
                                label = "screen"
                            ) { target ->
                                val blur by transition.animateDp(label = "blur") { st ->
                                    if (st == EnterExitState.Visible) 0.dp else 16.dp
                                }
                                Box(Modifier.fillMaxSize().blur(blur)) {
                                    when (target) {
                                        Screen.HOME -> HomeScreen(onOpen = { screen = it })
                                        Screen.DOC -> DocRepairScreen(
                                            onBack = { screen = Screen.HOME },
                                            onSettings = { screen = Screen.SETTINGS }
                                        )
                                        Screen.IMAGE -> ImageRepairScreen(
                                            onBack = { screen = Screen.HOME },
                                            onSendToDoc = { text ->
                                                Handoff.text = text
                                                screen = Screen.DOC
                                            }
                                        )
                                        Screen.SETTINGS -> SettingsScreen(onBack = { screen = Screen.HOME })
                                    }
                                }
                            }
                        }
                        UpdateDialogs()
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_VIEW) return
        val uri: Uri? = if (action == Intent.ACTION_VIEW) intent.data
        else IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        val type = intent.type ?: uri?.let { contentResolver.getType(it) } ?: ""
        when {
            uri != null && type.startsWith("image/") -> {
                Handoff.imageUri = uri; screenState.value = Screen.IMAGE
            }
            uri != null -> {
                Handoff.docUri = uri; screenState.value = Screen.DOC
            }
            !text.isNullOrBlank() -> {
                Handoff.text = text; screenState.value = Screen.DOC
            }
        }
    }
}

package com.pendentai

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.pendentai.theme.Alabaster
import com.pendentai.theme.WarmAlabasterTheme
import com.pendentai.ui.AppViewModel
import com.pendentai.ui.components.AppTab
import com.pendentai.ui.components.FloatingTaskbar
import com.pendentai.ui.components.PendentMotion
import com.pendentai.ui.components.WarmAuraBackground
import com.pendentai.ui.screens.ActivityScreen
import com.pendentai.ui.screens.HomeScreen
import com.pendentai.ui.screens.MemoryScreen
import com.pendentai.ui.screens.SettingsScreen

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WarmAlabasterTheme {
                var activeTab by remember { mutableStateOf(AppTab.HOME) }

                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) { results ->
                    vm.onMicPermissionChanged(results[Manifest.permission.RECORD_AUDIO] == true)
                }

                LaunchedEffect(Unit) {
                    val perms = buildList {
                        add(Manifest.permission.RECORD_AUDIO)
                        add(Manifest.permission.READ_CALENDAR)
                        add(Manifest.permission.WRITE_CALENDAR)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    permissionLauncher.launch(perms.toTypedArray())
                }

                val pending by vm.pendingActions.collectAsState()

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Alabaster.Background),
                ) {
                    WarmAuraBackground()

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding(),
                    ) {
                        AnimatedContent(
                            targetState = activeTab,
                            transitionSpec = {
                                (fadeIn(tween(PendentMotion.ENTER_MS, easing = PendentMotion.EaseOutStrong)) +
                                    scaleIn(initialScale = 0.985f, animationSpec = tween(PendentMotion.ENTER_MS, easing = PendentMotion.EaseOutStrong)))
                                    .togetherWith(
                                        fadeOut(tween(PendentMotion.EXIT_MS, easing = PendentMotion.EaseOutStrong))
                                    )
                            },
                            label = "tabTransition",
                        ) { tab ->
                            when (tab) {
                                AppTab.HOME -> HomeScreen(vm = vm, onOpenActivity = { activeTab = AppTab.ACTIVITY })
                                AppTab.ACTIVITY -> ActivityScreen(vm = vm)
                                AppTab.MEMORY -> MemoryScreen(vm = vm)
                                AppTab.SETTINGS -> SettingsScreen(vm = vm)
                            }
                        }

                        FloatingTaskbar(
                            activeTab = activeTab,
                            pendingCount = pending.size,
                            onSelect = { activeTab = it },
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }
        }
    }
}

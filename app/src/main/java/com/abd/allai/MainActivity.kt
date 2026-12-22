package com.abd.allai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

val Bg = Color(0xFF0B1220)
val SurfaceCard = Color(0xFF131E30)
val SurfaceMuted = Color(0xFF1A2942)
val Gold = Color(0xFFF5C451)
val Teal = Color(0xFF2DD4BF)
val TextMain = Color(0xFFE8EEF7)
val TextMuted = Color(0xFF9DB2CC)

private val AbdScheme = darkColorScheme(
    primary = Teal,
    onPrimary = Color(0xFF04211C),
    secondary = Gold,
    onSecondary = Color(0xFF2A1D00),
    background = Bg,
    onBackground = TextMain,
    surface = SurfaceCard,
    onSurface = TextMain,
    surfaceVariant = SurfaceMuted,
    onSurfaceVariant = TextMuted,
    outline = Color(0xFF2C405E)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = AbdScheme) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(modifier = Modifier.fillMaxSize(), color = Bg) {
                        AbdApp()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AbdApp(vm: AppViewModel = viewModel()) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm.notice) {
        val msg = vm.notice
        if (msg != null) {
            snackbar.showSnackbar(msg)
            vm.notice = null
        }
    }

    Scaffold(
        containerColor = Bg,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Bg,
                    titleContentColor = TextMain
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Psychology,
                            contentDescription = null,
                            tint = Gold,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                "عبد AI",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextMain
                            )
                            Text(
                                engineStatusText(vm),
                                fontSize = 12.sp,
                                color = TextMuted
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = SurfaceCard) {
                val items = listOf(
                    Tab.CHAT to Icons.Filled.Forum,
                    Tab.VIDEO to Icons.Filled.Movie,
                    Tab.MODELS to Icons.Filled.Psychology,
                    Tab.SETTINGS to Icons.Filled.Settings,
                    Tab.ABOUT to Icons.Filled.Info
                )
                items.forEach { (tab, icon) ->
                    NavigationBarItem(
                        selected = vm.tab == tab,
                        onClick = { vm.tab = tab },
                        icon = { Icon(icon, contentDescription = tab.title) },
                        label = { Text(tab.title) }
                    )
                }
            }
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (vm.tab) {
                Tab.CHAT -> ChatScreen(vm)
                Tab.VIDEO -> VideoScreen()
                Tab.MODELS -> ModelsScreen(vm)
                Tab.SETTINGS -> SettingsScreen(vm)
                Tab.ABOUT -> AboutScreen(vm)
            }
        }
    }
}

fun engineStatusText(vm: AppViewModel): String {
    val model = vm.activeModel
    return when (val state = vm.engineState) {
        is EngineState.Ready ->
            "${model?.nameEn ?: ""} • ${state.backend} • يعمل دون إنترنت"
        EngineState.Loading -> "جارٍ تحميل ${model?.nameEn ?: "النموذج"}…"
        EngineState.NoModel -> "اختر نموذجًا للبدء — مجاني بالكامل"
        is EngineState.Failed -> "المحرك متوقف — راجع الإعدادات"
    }
}

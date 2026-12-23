package io.github.ndev.spotsight

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.DisposableEffect
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.ndev.spotsight.choose.ChooseScreen
import io.github.ndev.spotsight.kept.KeptScreen
import io.github.ndev.spotsight.settings.SettingsScreen
import io.github.ndev.spotsight.spot.SpotScreen
import io.github.ndev.spotsight.settings.SpeedTestOffer
import io.github.ndev.spotsight.ui.C
import io.github.ndev.spotsight.ui.Ic
import io.github.ndev.spotsight.ui.SpotSightTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        if (savedInstanceState == null) handleShare(intent)
        setContent { SpotSightTheme { SpotSightApp() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (uri != null) App.instance.sharedPhoto.value = uri
    }
}

enum class Tab(val label: String) { SPOT("Spot"), CHOOSE("Choose"), KEPT("Kept"), SETTINGS("Settings") }

@Composable
fun SpotSightApp() {
    val app = App.instance
    var tab by rememberSaveable { mutableStateOf(Tab.SPOT) }
    val shared by app.sharedPhoto.collectAsState()
    val update by app.updates.available.collectAsState()
    LaunchedEffect(shared) { if (shared != null) tab = Tab.SPOT }

    Scaffold(
        containerColor = C.bg,
        // Each screen places itself around the status bar; the tab bar looks after the navigation bar.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            NavigationBar(containerColor = C.surface, tonalElevation = 0.dp) {
                for (t in Tab.entries) {
                    NavigationBarItem(
                        modifier = Modifier.testTag("tab-${t.name.lowercase()}"),
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = {
                            // A dot on Settings when a newer SpotSight is out.
                            if (t == Tab.SETTINGS && update != null) {
                                BadgedBox(badge = { Badge(containerColor = C.sky) }) { Icon(iconFor(t), contentDescription = null) }
                            } else {
                                Icon(iconFor(t), contentDescription = null, modifier = Modifier.size(24.dp))
                            }
                        },
                        label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = C.onAccent,
                            indicatorColor = C.accent,
                            selectedTextColor = C.text,
                            unselectedIconColor = C.muted,
                            unselectedTextColor = C.muted,
                        ),
                    )
                }
            }
        },
    ) { pad ->
        Box(
            Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .background(C.bg),
        ) {
            when (tab) {
                Tab.SPOT -> SpotScreen(onChoose = { tab = Tab.CHOOSE })
                Tab.CHOOSE -> ChooseScreen()
                Tab.KEPT -> KeptScreen()
                Tab.SETTINGS -> SettingsScreen()
            }
        }
    }
    // First launch: offer the speed test.
    SpeedTestOffer()
}

private fun iconFor(t: Tab): ImageVector = when (t) {
    Tab.SPOT -> Ic.spot
    Tab.CHOOSE -> Ic.choose
    Tab.KEPT -> Ic.kept
    Tab.SETTINGS -> Icons.Filled.Settings
}

/**
 * Shows the screen once the camera is allowed; asks for it otherwise. `extra` adds something that works
 * without the camera (looking at a photo).
 */
@Composable
fun CameraGate(extra: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var asked by rememberSaveable { mutableStateOf(false) }
    val activity = context as? Activity
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        asked = true
    }
    LaunchedEffect(Unit) { if (!granted && !asked) launcher.launch(Manifest.permission.CAMERA) }
    if (granted) {
        content()
    } else {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Camera needed", color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                "SpotSight names what the camera sees. Everything is recognised on this phone and nothing is uploaded.",
                color = C.muted,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = {
                    // After "Don't allow" twice Android stops asking: the app's settings page is the way then.
                    if (asked && activity?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA) } == false) {
                        runCatching {
                            context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                        }
                    } else {
                        launcher.launch(Manifest.permission.CAMERA)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.onAccent),
            ) { Text("Allow the camera") }
            if (extra != null) {
                Spacer(Modifier.height(12.dp))
                extra()
            }
        }
    }
    // Back from the app's settings page with the camera allowed.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME && !granted) {
                granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
}

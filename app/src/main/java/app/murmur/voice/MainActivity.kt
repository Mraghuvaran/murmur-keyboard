package app.murmur.voice

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.murmur.voice.keyboard.MurmurInputMethodService
import app.murmur.voice.ui.KeyboardViewModel
import app.murmur.voice.ui.screens.ModelsScreen
import app.murmur.voice.ui.theme.Ink
import app.murmur.voice.ui.theme.Lime
import app.murmur.voice.ui.theme.Mist
import app.murmur.voice.ui.theme.MurmurTheme
import app.murmur.voice.ui.theme.Surface
import app.murmur.voice.ui.theme.SurfaceHigh
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    private val vm: KeyboardViewModel by viewModels { KeyboardViewModel.Factory(applicationContext, (application as MurmurApp).container) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MurmurTheme { KeyboardApp(vm) } }
    }
}

private data class NavItem(val route: String, val label: String, val icon: ImageVector)

@Composable
private fun KeyboardApp(vm: KeyboardViewModel) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route ?: "setup"
    val destinations = listOf(
        NavItem("setup", "Setup", Icons.Outlined.Mic),
        NavItem("languages", "Languages", Icons.Outlined.Language),
    )
    ScaffoldWithNav(nav, route, destinations) { padding ->
        NavHost(nav, "setup", Modifier.padding(padding)) {
            composable("setup") { SetupScreen(vm) { nav.navigate("languages") } }
            composable("languages") { ModelsScreen(vm) }
        }
    }
}

@Composable
private fun ScaffoldWithNav(nav: NavHostController, route: String, items: List<NavItem>, content: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit) {
    androidx.compose.material3.Scaffold(
        containerColor = Ink,
        bottomBar = {
            NavigationBar(containerColor = Ink) {
                items.forEach { item ->
                    NavigationBarItem(
                        selected = route == item.route,
                        onClick = { nav.navigate(item.route) { launchSingleTop = true } },
                        icon = { Icon(item.icon, item.label) },
                        label = { Text(item.label) },
                    )
                }
            }
        },
        content = content,
    )
}

@Composable
private fun SetupScreen(vm: KeyboardViewModel, onLanguages: () -> Unit) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    val inputMethodManager = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    val lifecycleOwner = LocalLifecycleOwner.current
    var enabled by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(false) }
    var micGranted by remember { mutableStateOf(false) }
    var testText by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        micGranted = it
    }

    fun refreshStatus() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val component = ComponentName(context, MurmurInputMethodService::class.java)
        enabled = imm.enabledInputMethodList.any { it.component == component }
        val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        selected = current == component.flattenToString() || current == component.flattenToShortString() ||
            current?.contains(component.className) == true
        micGranted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refreshStatus() }
        lifecycleOwner.lifecycle.addObserver(observer)
        refreshStatus()
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
        Text("murmur", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 22.dp))
        Text("A keyboard that starts with your voice.", style = MaterialTheme.typography.bodyLarge, color = Mist)
        Spacer(Modifier.height(22.dp))
        VoiceHero()
        Spacer(Modifier.height(22.dp))
        StatusCard(enabled, selected, micGranted) { permission.launch(Manifest.permission.RECORD_AUDIO) }
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = {
                when {
                    !enabled -> context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                    !selected -> (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
                    else -> {
                        focus.requestFocus()
                        view.postDelayed({
                            view.rootView.findFocus()?.let { inputMethodManager.showSoftInput(it, SHOW_IMPLICIT) }
                            keyboardController?.show()
                        }, 100)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().height(54.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Ink),
        ) {
            Text(when { !enabled -> "Enable Murmur"; !selected -> "Choose Murmur"; else -> "Try voice typing" }, fontWeight = FontWeight.SemiBold)
        }
        if (enabled && selected) {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = testText,
                onValueChange = { testText = it },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                placeholder = { Text("Tap here, then hold the voice panel") }, singleLine = true,
                shape = RoundedCornerShape(18.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
        SectionTitle("Make it yours")
        Column(Modifier.padding(top = 10.dp).clip(RoundedCornerShape(22.dp)).background(Surface)) {
            Preference("Haptic feedback", "Subtle confirmation for every key", vm.settings.haptics) { vm.settings.updateHaptics(it) }
            Preference("Number row", "Keep digits within easy reach", vm.settings.numberRow) { vm.settings.updateNumberRow(it) }
            Preference("Larger keys", "Improve visibility and touch targets", vm.settings.largeText) { vm.settings.updateLargeText(it) }
            Preference("Auto-capitalize", "Capitalize the start of sentences", vm.settings.autoCapitalize) { vm.settings.updateAutoCapitalize(it) }
        }
        Spacer(Modifier.height(22.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Surface).clickable(onClick = onLanguages).padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Language, null, tint = Lime)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text("Languages", style = MaterialTheme.typography.titleMedium)
                Text("English, Russian, and Ukrainian are bundled. Add more voices for offline dictation.", style = MaterialTheme.typography.bodyMedium, color = Mist)
            }
            Text("›", style = MaterialTheme.typography.headlineMedium)
        }
        Spacer(Modifier.height(22.dp))
        PrivacyCard()
        Spacer(Modifier.height(30.dp))
    }
}

@Composable
private fun VoiceHero() {
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(0f, 6.28f, infiniteRepeatable(tween(2600)), label = "phase")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(SurfaceHigh).padding(24.dp)) {
        Text("Say it.\nSee it.", style = MaterialTheme.typography.displaySmall.copy(fontSize = 42.sp, lineHeight = 44.sp))
        Spacer(Modifier.height(18.dp))
        Canvas(Modifier.fillMaxWidth().height(64.dp)) {
            val bars = 46
            for (i in 0 until bars) {
                val x = size.width * i / (bars - 1)
                val wave = (sin(i * 0.62f + phase) + 1f) / 2f
                val h = 8f + wave * size.height * 0.72f
                drawLine(Lime, Offset(x, size.height / 2 - h / 2), Offset(x, size.height / 2 + h / 2), strokeWidth = 4f)
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("Hold the voice panel while you speak. Release to insert naturally formatted text.", color = Mist, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun StatusCard(enabled: Boolean, selected: Boolean, micGranted: Boolean, onAllowMic: () -> Unit) {
    val steps = listOf(
        "Enable Murmur in Android settings" to enabled,
        "Choose Murmur as your keyboard" to selected,
        "Allow microphone for voice typing" to micGranted,
    )
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Surface).padding(18.dp)) {
        steps.forEach { (label, done) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(26.dp).height(26.dp).clip(RoundedCornerShape(50)).background(if (done) Lime else SurfaceHigh), contentAlignment = Alignment.Center) {
                    if (done) Icon(Icons.Outlined.Check, null, tint = Ink, modifier = Modifier.width(16.dp).height(16.dp))
                }
                val display = when {
                    done && label.startsWith("Enable") -> "Murmur is enabled"
                    done && label.startsWith("Choose") -> "Murmur is your keyboard"
                    done && label.startsWith("Allow") -> "Microphone access allowed"
                    else -> label
                }
                Text(display, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium, color = if (done) Mist else MaterialTheme.colorScheme.onSurface)
            }
        }
        if (enabled && !micGranted) {
            Text("Allow microphone", Modifier.clip(RoundedCornerShape(50)).background(Lime).clickable(onClick = onAllowMic).padding(horizontal = 16.dp, vertical = 9.dp), color = Ink, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun Preference(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Mist)
        }
        Switch(checked, onChange)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelLarge, color = Mist)
}

@Composable
private fun PrivacyCard() {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Surface).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Lock, null, tint = Lime)
            Text("Private by design", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium)
        }
        Text("Speech recognition runs on your device. No account, ads, analytics, or cloud transcription. Your words never become someone else's data.",
            Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Mist)
        Text("Free and open source · GPL-3.0", Modifier.padding(top = 12.dp), color = Lime, style = MaterialTheme.typography.labelLarge)
    }
}

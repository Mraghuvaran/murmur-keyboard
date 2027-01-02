package app.murmur.voice

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.core.content.ContextCompat
import android.net.Uri
import app.murmur.voice.overlay.MurmurBubbleService
import app.murmur.voice.overlay.OverlayBridge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.murmur.voice.keyboard.KeyFeedbackLevels
import app.murmur.voice.keyboard.KeyHaptics
import app.murmur.voice.keyboard.KeySoundPlayer
import app.murmur.voice.keyboard.MurmurInputMethodService
import app.murmur.voice.ui.KeyboardViewModel
import app.murmur.voice.ui.components.Dot
import app.murmur.voice.ui.components.SectionLabel
import app.murmur.voice.ui.screens.ModelsScreen
import app.murmur.voice.ui.theme.Hairline
import app.murmur.voice.ui.theme.Ink
import app.murmur.voice.ui.theme.Lime
import app.murmur.voice.ui.theme.LimeDark
import app.murmur.voice.ui.theme.Mist
import app.murmur.voice.ui.theme.MurmurTheme
import app.murmur.voice.ui.theme.Outline
import app.murmur.voice.ui.theme.Paper
import app.murmur.voice.ui.theme.Surface
import app.murmur.voice.ui.theme.SurfaceHigh
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    private val vm: KeyboardViewModel by viewModels { KeyboardViewModel.Factory(applicationContext, (application as MurmurApp).container) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // One entry per fresh launch: enough context for a copied log without spamming it.
        if (savedInstanceState == null) Diagnostics.event("app opened")
        val darkBar = Ink.toArgb()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(darkBar),
            navigationBarStyle = SystemBarStyle.dark(darkBar),
        )
        setContent { MurmurTheme { KeyboardApp(vm) } }
    }
}

private data class NavItem(val route: String, val labelRes: Int, val icon: ImageVector)

@Composable
private fun KeyboardApp(vm: KeyboardViewModel) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route ?: "setup"
    val destinations = listOf(
        NavItem("setup", R.string.nav_setup, Icons.Outlined.Mic),
        NavItem("languages", R.string.nav_languages, Icons.Outlined.Language),
        NavItem("about", R.string.nav_about, Icons.Outlined.Info),
    )
    ScaffoldWithNav(nav, route, destinations) { padding ->
        NavHost(nav, "setup", Modifier.padding(padding)) {
            composable("setup") { SetupScreen(vm) { nav.navigate("languages") } }
            composable("languages") { ModelsScreen(vm) }
            composable("about") { AboutScreen() }
        }
    }
}

@Composable
private fun ScaffoldWithNav(
    nav: NavHostController,
    route: String,
    items: List<NavItem>,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        containerColor = Ink,
        bottomBar = {
            Column {
                HorizontalDivider(color = Hairline, thickness = 1.dp)
                NavigationBar(containerColor = Ink, tonalElevation = 0.dp) {
                    items.forEach { item ->
                        val label = stringResource(item.labelRes)
                        NavigationBarItem(
                            selected = route == item.route,
                            onClick = { nav.navigate(item.route) { launchSingleTop = true } },
                            icon = { Icon(item.icon, label) },
                            label = { Text(label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Lime,
                                selectedTextColor = Lime,
                                indicatorColor = LimeDark,
                                unselectedIconColor = Mist,
                                unselectedTextColor = Mist,
                            ),
                        )
                    }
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
    val bubbleOn = vm.settings.bubbleEnabled
    var overlayPermission by remember { mutableStateOf(false) }
    var overlayTyping by remember { mutableStateOf(false) }
    val previewHaptics = remember(context) { KeyHaptics(context) }
    val previewSound = remember(context) { KeySoundPlayer(context) }
    var lastPreviewAt by remember { mutableStateOf(0L) }
    DisposableEffect(previewHaptics, previewSound) {
        onDispose {
            previewHaptics.release()
            previewSound.release()
        }
    }
    val focus = remember { FocusRequester() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micGranted = granted
        if (granted && vm.settings.bubbleEnabled && Settings.canDrawOverlays(context)) {
            ContextCompat.startForegroundService(context, Intent(context, MurmurBubbleService::class.java))
        }
    }
    val density = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0

    fun refreshStatus() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val component = ComponentName(context, MurmurInputMethodService::class.java)
        enabled = imm.enabledInputMethodList.any { it.component == component }
        val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        selected = current == component.flattenToString() || current == component.flattenToShortString() ||
            current?.contains(component.className) == true
        micGranted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        overlayPermission = Settings.canDrawOverlays(context)
        overlayTyping = OverlayBridge.isEnabled(context)
        vm.settings.reload()
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshStatus()
                // Keep an enabled bubble alive across updates/reboots when Murmur is opened.
                // On Android 14+ (targetSdk 36), a microphone foreground service requires RECORD_AUDIO.
                val hasMic = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                if (vm.settings.bubbleEnabled && Settings.canDrawOverlays(context) && hasMic) {
                    ContextCompat.startForegroundService(context, Intent(context, MurmurBubbleService::class.java))
                }
            }
        }
        val imeObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                refreshStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        context.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD),
            false,
            imeObserver,
        )
        refreshStatus()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            context.contentResolver.unregisterContentObserver(imeObserver)
        }
    }

    fun startBubble() {
        vm.settings.updateBubbleEnabled(true)
        if (!Settings.canDrawOverlays(context)) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        // On Android 14+ (targetSdk 36), starting a microphone FGS without RECORD_AUDIO crashes.
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        // A foreground service, not an activity: starts the overlay with its microphone FGS type.
        ContextCompat.startForegroundService(context, Intent(context, MurmurBubbleService::class.java))
        overlayTyping = OverlayBridge.isEnabled(context)
    }

    fun stopBubble() {
        vm.settings.updateBubbleEnabled(false)
        context.stopService(Intent(context, MurmurBubbleService::class.java))
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = buildAnnotatedString {
                    append(stringResource(R.string.setup_wordmark))
                    withStyle(SpanStyle(color = Lime)) { append(".") }
                },
                style = MaterialTheme.typography.headlineMedium,
            )
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(SurfaceHigh)
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Dot(Lime)
                Text(stringResource(R.string.offline_badge), style = MaterialTheme.typography.labelMedium, color = Mist)
            }
        }
        Text(
            stringResource(R.string.setup_tagline),
            style = MaterialTheme.typography.bodyMedium,
            color = Mist,
            modifier = Modifier.padding(top = 2.dp),
        )

        if (!imeVisible) {
            Spacer(Modifier.height(20.dp))
            VoiceHero()
        }
        Spacer(Modifier.height(16.dp))
        StatusCard(enabled, selected, micGranted)
        Spacer(Modifier.height(14.dp))

        Button(
            onClick = {
                when {
                    !enabled -> context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                    !selected -> (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
                    !micGranted -> permission.launch(Manifest.permission.RECORD_AUDIO)
                    else -> {
                        focus.requestFocus()
                        view.postDelayed({
                            view.rootView.findFocus()?.let { inputMethodManager.showSoftInput(it, SHOW_IMPLICIT) }
                            keyboardController?.show()
                        }, 100)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Ink),
        ) {
            val icon = when {
                !enabled -> Icons.Outlined.Settings
                !selected -> Icons.Outlined.Keyboard
                else -> Icons.Outlined.Mic
            }
            val label = stringResource(
                when {
                    !enabled -> R.string.cta_enable
                    !selected -> R.string.cta_choose
                    !micGranted -> R.string.cta_allow_mic
                    else -> R.string.cta_try
                },
            )
            Icon(icon, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp))
        }

        if (enabled && selected && micGranted) {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = testText,
                onValueChange = { testText = it },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                placeholder = {
                    Text(stringResource(R.string.test_field_placeholder), color = Mist, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                leadingIcon = { Icon(Icons.Outlined.Mic, null, tint = Lime, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (testText.isNotEmpty()) {
                        IconButton(onClick = { testText = "" }) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.test_field_clear), tint = Mist, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Lime,
                    unfocusedBorderColor = Hairline,
                    focusedContainerColor = Surface,
                    unfocusedContainerColor = Surface,
                    cursorColor = Lime,
                    focusedTextColor = Paper,
                    unfocusedTextColor = Paper,
                ),
            )
        }

        Spacer(Modifier.height(26.dp))
        SectionLabel(stringResource(R.string.section_make_it_yours))
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Surface),
        ) {
            Preference(stringResource(R.string.pref_haptics_title), stringResource(R.string.pref_haptics_body), vm.settings.haptics) { vm.settings.updateHaptics(it) }
            HorizontalDivider(color = Hairline, modifier = Modifier.padding(horizontal = 18.dp))
            LevelPreference(
                title = stringResource(R.string.pref_vibration_title),
                subtitle = stringResource(R.string.pref_vibration_body),
                value = vm.settings.vibrationStrength,
                enabled = vm.settings.haptics,
            ) { level ->
                vm.settings.updateVibrationStrength(level)
                val now = System.currentTimeMillis()
                if (now - lastPreviewAt > 120L && level > 0) {
                    lastPreviewAt = now
                    previewHaptics.tick(level)
                }
            }
            HorizontalDivider(color = Hairline, modifier = Modifier.padding(horizontal = 18.dp))
            Preference(stringResource(R.string.pref_sounds_title), stringResource(R.string.pref_sounds_body), vm.settings.keySounds) { vm.settings.updateKeySounds(it) }
            HorizontalDivider(color = Hairline, modifier = Modifier.padding(horizontal = 18.dp))
            LevelPreference(
                title = stringResource(R.string.pref_sound_volume_title),
                subtitle = stringResource(R.string.pref_sound_volume_body),
                value = vm.settings.soundVolume,
                enabled = vm.settings.keySounds,
            ) { level ->
                vm.settings.updateSoundVolume(level)
                val now = System.currentTimeMillis()
                if (now - lastPreviewAt > 120L && level > 0) {
                    lastPreviewAt = now
                    previewSound.play(1f, KeyFeedbackLevels.soundGain(level))
                }
            }
            HorizontalDivider(color = Hairline, modifier = Modifier.padding(horizontal = 18.dp))
            Preference(stringResource(R.string.pref_rainbow_title), stringResource(R.string.pref_rainbow_body), vm.settings.rainbowTaps) { vm.settings.updateRainbowTaps(it) }
            HorizontalDivider(color = Hairline, modifier = Modifier.padding(horizontal = 18.dp))
            Preference(stringResource(R.string.pref_number_title), stringResource(R.string.pref_number_body), vm.settings.numberRow) { vm.settings.updateNumberRow(it) }
            HorizontalDivider(color = Hairline, modifier = Modifier.padding(horizontal = 18.dp))
            Preference(stringResource(R.string.pref_large_title), stringResource(R.string.pref_large_body), vm.settings.largeText) { vm.settings.updateLargeText(it) }
            HorizontalDivider(color = Hairline, modifier = Modifier.padding(horizontal = 18.dp))
            Preference(stringResource(R.string.pref_autocap_title), stringResource(R.string.pref_autocap_body), vm.settings.autoCapitalize) { vm.settings.updateAutoCapitalize(it) }
            HorizontalDivider(color = Hairline, modifier = Modifier.padding(horizontal = 18.dp))
            Preference(stringResource(R.string.pref_autocorrect_title), stringResource(R.string.pref_autocorrect_body), vm.settings.autocorrect) { vm.settings.updateAutocorrect(it) }
            HorizontalDivider(color = Hairline, modifier = Modifier.padding(horizontal = 18.dp))
            Preference(stringResource(R.string.pref_suggestions_title), stringResource(R.string.pref_suggestions_body), vm.settings.suggestions) { vm.settings.updateSuggestions(it) }
        }

        Spacer(Modifier.height(16.dp))
        SectionLabel(stringResource(R.string.bubble_section))
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Surface),
        ) {
            Preference(stringResource(R.string.bubble_toggle_title), stringResource(R.string.bubble_toggle_body), bubbleOn) { on ->
                if (on) startBubble() else stopBubble()
            }
            if (bubbleOn && !overlayPermission) {
                Text(
                    stringResource(R.string.bubble_permission_needed),
                    style = MaterialTheme.typography.bodySmall,
                    color = Mist,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                )
            }
            if (bubbleOn && overlayPermission && !micGranted) {
                Text(
                    stringResource(R.string.step_mic_pending),
                    style = MaterialTheme.typography.bodySmall,
                    color = Mist,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                )
            }
            if (bubbleOn && overlayPermission) {
                HorizontalDivider(color = Hairline, modifier = Modifier.padding(horizontal = 18.dp))
                Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                    Text(
                        stringResource(R.string.bubble_mode_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = Paper,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "insert" to stringResource(R.string.bubble_mode_insert),
                            "ask" to stringResource(R.string.bubble_mode_ask),
                            "clipboard" to stringResource(R.string.bubble_mode_clipboard),
                        ).forEach { (mode, label) ->
                            val selectedMode = vm.settings.bubbleTargetMode == mode
                            Box(
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 42.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selectedMode) Lime else SurfaceHigh)
                                    .clickable { vm.settings.updateBubbleTargetMode(mode) }
                                    .padding(horizontal = 6.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selectedMode) Ink else Paper,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                    Text(
                        when (vm.settings.bubbleTargetMode) {
                            "insert" -> stringResource(R.string.bubble_mode_insert_body)
                            "clipboard" -> stringResource(R.string.bubble_mode_clipboard_body)
                            else -> stringResource(R.string.bubble_mode_ask_body)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Mist,
                        modifier = Modifier.padding(top = 8.dp, bottom = 10.dp),
                    )
                    HorizontalDivider(color = Hairline)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (overlayTyping) stringResource(R.string.bubble_a11y_ready) else stringResource(R.string.bubble_a11y_prompt),
                        style = MaterialTheme.typography.bodySmall,
                        color = Mist,
                    )
                    if (!overlayTyping) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(R.string.bubble_a11y_action),
                            style = MaterialTheme.typography.labelLarge,
                            color = Lime,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    context.startActivity(OverlayBridge.settingsIntent(context))
                                }
                                .padding(horizontal = 4.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionLabel(stringResource(R.string.section_keyboard_height))
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                0 to stringResource(R.string.height_compact),
                1 to stringResource(R.string.height_default),
                2 to stringResource(R.string.height_tall),
            ).forEach { (value, label) ->
                val selectedHeight = vm.settings.keyboardHeight == value
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (selectedHeight) Lime else SurfaceHigh)
                        .clickable { vm.settings.updateKeyboardHeight(value) }
                        .padding(horizontal = 6.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selectedHeight) Ink else Paper,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Surface)
                .clickable(onClick = onLanguages)
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(LimeDark),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Language, null, tint = Lime, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(stringResource(R.string.languages_card_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.languages_card_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = Mist,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = Mist)
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun VoiceHero() {
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2800, easing = LinearEasing)),
        label = "phase",
    )
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(SurfaceHigh)
            .padding(22.dp),
    ) {
        Text(
            stringResource(R.string.hero_title),
            style = MaterialTheme.typography.displaySmall.copy(fontSize = 40.sp, lineHeight = 42.sp),
        )
        Spacer(Modifier.height(18.dp))
        Canvas(Modifier.fillMaxWidth().height(56.dp)) {
            val bars = 40
            val stroke = 3.dp.toPx()
            for (i in 0 until bars) {
                val t = i.toFloat() / (bars - 1)
                val x = size.width * t
                val envelope = 0.22f + 0.78f * sin(t * PI).toFloat()
                val wave = (sin(i * 0.62f + phase) + 1f) / 2f
                val h = (6.dp.toPx() + wave * size.height * 0.78f * envelope).coerceAtMost(size.height)
                drawLine(
                    color = Lime.copy(alpha = 0.35f + 0.65f * envelope),
                    start = Offset(x, size.height / 2 - h / 2),
                    end = Offset(x, size.height / 2 + h / 2),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(stringResource(R.string.hero_body), color = Mist, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun StatusCard(enabled: Boolean, selected: Boolean, micGranted: Boolean) {
    if (enabled && selected && micGranted) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Surface)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Lime),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Check, null, tint = Ink, modifier = Modifier.size(14.dp))
            }
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(stringResource(R.string.status_ready_title), style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp), color = Paper)
                Text(stringResource(R.string.status_ready_body), style = MaterialTheme.typography.bodySmall, color = Mist)
            }
        }
        return
    }
    val steps = listOf(
        Triple(R.string.step_enable_pending, R.string.step_enable_done, enabled),
        Triple(R.string.step_choose_pending, R.string.step_choose_done, selected),
        Triple(R.string.step_mic_pending, R.string.step_mic_done, micGranted),
    )
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Surface)
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        steps.forEachIndexed { index, (pendingRes, doneRes, done) ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (done) Lime else SurfaceHigh)
                        .border(if (done) 0.dp else 1.dp, if (done) Lime else Outline, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (done) {
                        Icon(Icons.Outlined.Check, null, tint = Ink, modifier = Modifier.size(15.dp))
                    } else {
                        Text("${index + 1}", style = MaterialTheme.typography.labelMedium, color = Mist)
                    }
                }
                Text(
                    stringResource(if (done) doneRes else pendingRes),
                    Modifier.padding(start = 12.dp).weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (done) Mist else Paper,
                )
            }
            if (index < steps.lastIndex) {
                HorizontalDivider(color = Hairline, modifier = Modifier.padding(start = 38.dp))
            }
        }
    }
}

@Composable
private fun Preference(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Mist, modifier = Modifier.padding(top = 2.dp))
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Ink,
                checkedTrackColor = Lime,
                uncheckedThumbColor = Mist,
                uncheckedTrackColor = SurfaceHigh,
                uncheckedBorderColor = Outline,
            ),
        )
    }
}

/** Switch row's companion: a 0–100 level slider for Murmur-side sound volume or vibration strength. */
@Composable
private fun LevelPreference(title: String, subtitle: String, value: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .padding(bottom = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                    color = if (enabled) Paper else Mist,
                )
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Mist, modifier = Modifier.padding(top = 2.dp))
            }
            Text(
                stringResource(R.string.pref_percent_value, value),
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) Lime else Mist,
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            enabled = enabled,
            valueRange = 0f..100f,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            colors = SliderDefaults.colors(
                thumbColor = Lime,
                activeTrackColor = Lime,
                inactiveTrackColor = SurfaceHigh,
                disabledThumbColor = Outline,
                disabledActiveTrackColor = Outline,
                disabledInactiveTrackColor = SurfaceHigh,
            ),
        )
    }
}

@Composable
private fun AboutScreen() {
    val context = LocalContext.current
    val version = remember { BuildConfig.VERSION_NAME }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Text(
            stringResource(R.string.about_title),
            style = MaterialTheme.typography.displaySmall,
            modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
        )
        Text(
            stringResource(R.string.about_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = Mist,
            modifier = Modifier.padding(bottom = 14.dp),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(LimeDark)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.about_version, version),
                style = MaterialTheme.typography.labelLarge,
                color = Lime,
            )
        }
        Spacer(Modifier.height(14.dp))
        PrivacyCard()
        Spacer(Modifier.height(14.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Surface)
                .padding(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(LimeDark),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Code, null, tint = Lime, modifier = Modifier.size(18.dp))
                }
                Text(stringResource(R.string.about_source_title), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp))
            }
            Text(
                stringResource(R.string.about_source_body),
                Modifier.padding(top = 10.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = Mist,
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/Mraghuvaran/murmur-keyboard".toUri()))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, "https://github.com/Mraghuvaran/murmur-keyboard", Toast.LENGTH_LONG).show()
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = LimeDark, contentColor = Lime),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
            ) {
                Text(stringResource(R.string.about_source_action), style = MaterialTheme.typography.labelLarge)
            }
        }
        Spacer(Modifier.height(14.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Surface)
                .padding(18.dp),
        ) {
            Text(stringResource(R.string.about_licenses_title), style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp))
            Text(
                stringResource(R.string.about_licenses_body),
                Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = Mist,
            )
        }
        Spacer(Modifier.height(14.dp))
        DiagnosticsCard()
        Spacer(Modifier.height(14.dp))
        SupportCard()
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun PrivacyCard() {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Surface)
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(LimeDark),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Lock, null, tint = Lime, modifier = Modifier.size(18.dp))
            }
            Text(stringResource(R.string.privacy_title), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp))
        }
        Text(
            stringResource(R.string.privacy_body),
            Modifier.padding(top = 10.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = Mist,
        )
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(LimeDark)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Text(stringResource(R.string.privacy_badge), color = Lime, style = MaterialTheme.typography.labelMedium)
        }
    }
}

private const val DONATION_UPI_ID = "raghuvaranchowdary1@ybl"

@Composable
private fun DiagnosticsCard() {
    val context = LocalContext.current

    fun copyDiagnostics() {
        val snapshot = Diagnostics.snapshot()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard != null) {
            try {
                clipboard.setPrimaryClip(ClipData.newPlainText("Murmur diagnostics", snapshot))
                Toast.makeText(context, context.getString(R.string.toast_diag_copied), Toast.LENGTH_SHORT).show()
                return
            } catch (_: Throwable) {
                // Fall through to the failure toast below.
            }
        }
        Toast.makeText(context, context.getString(R.string.toast_diag_failed), Toast.LENGTH_SHORT).show()
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Surface)
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(LimeDark),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.ContentCopy, null, tint = Lime, modifier = Modifier.size(18.dp))
            }
            Text(
                stringResource(R.string.about_diag_title),
                Modifier.padding(start = 12.dp),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
            )
        }
        Text(
            stringResource(R.string.about_diag_body),
            Modifier.padding(top = 10.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = Mist,
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = ::copyDiagnostics,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(containerColor = LimeDark, contentColor = Lime),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
        ) {
            Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(7.dp))
            Text(stringResource(R.string.about_diag_action), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun SupportCard() {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    fun copyUpi(showToast: Boolean = true) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Murmur UPI ID", DONATION_UPI_ID))
        copied = true
        if (showToast) Toast.makeText(context, context.getString(R.string.toast_upi_copied), Toast.LENGTH_SHORT).show()
    }

    fun openUpi() {
        val uri = "upi://pay?pa=$DONATION_UPI_ID&pn=Murmur%20Keyboard&cu=INR".toUri()
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            copyUpi(showToast = false)
            Toast.makeText(context, context.getString(R.string.toast_no_upi), Toast.LENGTH_LONG).show()
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Surface)
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(LimeDark),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.FavoriteBorder, null, tint = Lime, modifier = Modifier.size(18.dp))
            }
            Text(stringResource(R.string.support_title), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp))
        }
        Text(
            stringResource(R.string.support_body),
            Modifier.padding(top = 10.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = Mist,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(SurfaceHigh)
                .clickable { copyUpi() }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                DONATION_UPI_ID,
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                color = Paper,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(if (copied) R.string.support_copied else R.string.support_copy),
                style = MaterialTheme.typography.labelLarge,
                color = Lime,
            )
            Icon(
                if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                contentDescription = stringResource(R.string.support_copy_cd),
                tint = Lime,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = ::openUpi,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(containerColor = LimeDark, contentColor = Lime),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
        ) {
            Icon(Icons.Outlined.FavoriteBorder, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(7.dp))
            Text(stringResource(R.string.support_donate), style = MaterialTheme.typography.labelLarge)
        }
    }
}

package com.example.pocketassistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.widget.Toast
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        FloatingBubble.hide()
        AssistantNotification.hide(this)
    }

    // Leaving the app, including when a command opens another one
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !isFinishing) {
            AssistantNotification.show(this)
            FloatingBubble.show(this, ViewModelProvider(this)[ChatViewModel::class.java])
        }
    }

    override fun onDestroy() {
        FloatingBubble.hide()
        AssistantNotification.hide(this)
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Vault.migrate(this)
        setContent {
            val colors = if (isSystemInDarkTheme()) dynamicDarkColorScheme(this)
            else dynamicLightColorScheme(this)
            val prefs = getSharedPreferences("ui", MODE_PRIVATE)
            var screen by rememberSaveable {
                mutableStateOf(if (prefs.getBoolean("seen", false)) "home" else "access")
            }
            var start by rememberSaveable { mutableStateOf("") }
            // Created here so the model starts loading on the home screen
            val vm: ChatViewModel = viewModel()
            val home = { screen = "home" }
            BackHandler(screen != "home") { screen = "home" }
            MaterialTheme(colors) {
                Surface(Modifier.fillMaxSize()) {
                    when (screen) {
                        "access" -> PermissionsScreen {
                            prefs.edit().putBoolean("seen", true).apply()
                            screen = "home"
                        }
                        "history" -> HistoryScreen(home)
                        "model" -> ModelScreen(vm, home)
                        "data" -> DataScreen(vm, home)
                        "chat" -> ChatScreen(vm, start, { start = "" }, home)
                        else -> HomeScreen(vm, { screen = it }) { start = it; screen = "chat" }
                    }
                }
            }
        }
    }
}

@Composable
fun ChatScreen(vm: ChatViewModel, start: String, onStarted: () -> Unit, onHome: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var heard by remember { mutableStateOf(false) }
    var voiceNote by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    val speaker = rememberSpeaker()

    val ui = remember { context.getSharedPreferences("ui", 0) }
    var language by remember { mutableStateOf(ui.getString("voice", "en-IN")!!) }
    val speechIntent = remember(language) {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
    }
    val currentIntent by rememberUpdatedState(speechIntent)
    // On-device only, so audio is not sent to a server
    val recognizer = remember {
        if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else null
    }
    DisposableEffect(recognizer) {
        fun words(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(b: Bundle?) { words(b)?.let { input = it } }
            override fun onResults(b: Bundle?) {
                listening = false
                words(b)?.let { input = it; heard = true }
            }
            override fun onError(error: Int) {
                listening = false
                voiceNote = if (error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
                    recognizer.triggerModelDownload(currentIntent)
                    "Downloading the offline language pack. Try again shortly."
                } else if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED) {
                    "This language is not available offline on this phone"
                } else "Didn't catch that (error $error)"
            }
            override fun onReadyForSpeech(b: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(type: Int, b: Bundle?) {}
        })
        onDispose { recognizer?.destroy() }
    }

    fun listen() {
        speaker.stop()
        voiceNote = ""
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            (context as ComponentActivity).requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
        } else if (recognizer == null) {
            voiceNote = "Offline speech recognition is not available"
        } else {
            input = ""; heard = false; listening = true
            recognizer.startListening(speechIntent)
        }
    }

    // Tells the user early whether the offline language pack is there
    fun checkLanguage(intent: Intent, tag: String) {
        voiceNote = ""
        if (recognizer == null || Build.VERSION.SDK_INT < 33) return
        recognizer.checkRecognitionSupport(intent, context.mainExecutor, object : RecognitionSupportCallback {
            override fun onSupportResult(support: RecognitionSupport) {
                fun has(list: List<String>) = list.any { it.startsWith(tag.take(2)) }
                when {
                    has(support.installedOnDeviceLanguages) -> voiceNote = ""
                    has(support.supportedOnDeviceLanguages) || has(support.pendingOnDeviceLanguages) -> {
                        recognizer.triggerModelDownload(intent)
                        voiceNote = "Language pack needed. Allow the download, then try the mic"
                    }
                    else -> voiceNote = "This language is not available offline on this phone"
                }
            }
            override fun onError(error: Int) { voiceNote = "Could not check this language" }
        })
    }

    LaunchedEffect(start, state.ready) {
        if (start.endsWith(" ")) { input = start; onStarted() }
        else if (start.isNotEmpty() && state.ready) { vm.send(start); onStarted() }
    }

    fun send(text: String) {
        vm.send(text); input = ""; heard = false
    }

    LaunchedEffect(state.chat.size, state.chat.lastOrNull()?.text) {
        if (state.chat.isNotEmpty()) list.scrollToItem(state.chat.lastIndex, Int.MAX_VALUE / 2)
    }

    Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Pocket Assistant", style = MaterialTheme.typography.titleLarge)
                Text(state.status, style = MaterialTheme.typography.labelSmall)
            }
            TextButton(onClick = { vm.newChat() }, enabled = state.ready) { Text("New chat") }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onHome) { Text("⌂ Home") }
            listOf("en-IN" to "English", "hi-IN" to "हिन्दी", "gu-IN" to "ગુજરાતી").forEach { (tag, label) ->
                FilterChip(selected = language == tag, label = { Text(label) }, onClick = {
                    language = tag
                    ui.edit().putString("voice", tag).apply()
                    checkLanguage(Intent(speechIntent).putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag), tag)
                })
            }
        }

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.chat) { item ->
                Row(verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.weight(1f)) { Bubble(item) }
                    if (item.kind == Kind.BOT) SpeakButton(speaker, item.text)
                }
            }
        }

        if (state.chat.isEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                listOf("What meetings do I have tomorrow?", "Summarize my messages", "Turn on the flashlight")
                    .forEach { SuggestionChip(onClick = { send(it) }, label = { Text(it) }, enabled = state.ready) }
            }
        }

        state.pending?.let {
            Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text(it.question)
                    Row {
                        Button(onClick = { vm.answer(true) }) { Text("Confirm") }
                        TextButton(onClick = { vm.answer(false) }) { Text("Cancel") }
                    }
                }
            }
        }

        state.routine?.let { r ->
            Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.padding(12.dp)) {
                    if (r.asking != null) {
                        Text("Do you want to ${r.asking} routine ${r.name}?")
                        Row {
                            Button(onClick = { vm.routines.confirm(true) }) { Text("Yes") }
                            TextButton(onClick = { vm.routines.confirm(false) }) { Text("No") }
                        }
                    } else {
                        Text("Routine ${r.name}: ${if (r.paused) "paused" else "running"}")
                        Row {
                            if (r.paused) Button(onClick = { vm.routines.setPaused(false) }) { Text("Resume") }
                            else Button(onClick = { vm.routines.ask("pause") }) { Text("Pause") }
                            TextButton(onClick = { vm.routines.ask("stop") }) { Text("Stop") }
                        }
                    }
                }
            }
        }

        if (listening) Text("Listening…", color = MaterialTheme.colorScheme.primary)
        if (heard) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Is this right? Edit or send.", Modifier.weight(1f))
            TextButton(onClick = { input = ""; heard = false }) { Text("Discard") }
        }
        if (voiceNote.isNotEmpty()) Text(voiceNote, color = MaterialTheme.colorScheme.error)

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(24.dp),
                placeholder = { Text("Ask or tap the mic") },
                maxLines = 4
            )
            Spacer(Modifier.width(8.dp))
            if (input.isBlank() || listening) {
                FilledTonalButton(
                    onClick = { if (listening) recognizer?.stopListening() else listen() },
                    enabled = state.ready
                ) { Text(if (listening) "⏹" else "🎤") }
            } else {
                Button(onClick = { send(input) }, enabled = state.ready || state.routine != null) { Text("Send") }
            }
        }
    }
}

@Composable
private fun Bubble(item: ChatItem) {
    if (item.kind == Kind.ACTION) {
        ActionCard(item.text)
        return
    }
    val c = MaterialTheme.colorScheme
    val color = when (item.kind) {
        Kind.USER -> c.primaryContainer
        Kind.ACTION -> c.tertiaryContainer
        Kind.BOT -> c.surfaceVariant
        Kind.FILE -> c.secondaryContainer
    }
    val context = LocalContext.current
    val open = Modifier.clickable(enabled = item.uri != null) {
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(item.uri, item.mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { context.startActivity(view) }
            .onFailure { Toast.makeText(context, "No app can open this file", Toast.LENGTH_SHORT).show() }
    }
    Box(Modifier.fillMaxWidth(), if (item.kind == Kind.USER) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(color = color, shape = RoundedCornerShape(16.dp), modifier = Modifier.widthIn(max = 300.dp).then(open)) {
            val mark = when (item.kind) { Kind.ACTION -> "⚙ "; Kind.FILE -> "📄 "; else -> "" }
            val text = if (item.kind == Kind.BOT) formatted(item.text) else AnnotatedString(mark + item.text)
            if (item.kind == Kind.BOT) SelectionContainer { Text(text, Modifier.padding(12.dp)) }
            else Text(text, Modifier.padding(12.dp))
        }
    }
}

// Turns the model's Markdown into bullets and bold text instead of showing symbols
private fun formatted(raw: String): AnnotatedString {
    val clean = raw
        .replace(Regex("""(?m)^(\s*)[*-]\s+"""), "$1• ")
        .replace(Regex("""(?m)^#{1,6}\s*"""), "")
    return buildAnnotatedString {
        clean.split("**").forEachIndexed { i, part ->
            val plain = part.replace(Regex("""\*(\S[^*\n]*?)\*"""), "$1")
            if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(plain) }
            else append(plain)
        }
    }
}
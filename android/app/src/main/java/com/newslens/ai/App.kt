package com.newslens.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

internal enum class Screen { Analyze, History, About }

@Composable
fun NewsLensApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("newslens", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var server by remember {
        mutableStateOf(prefs.getString("server", BuildConfig.DEFAULT_SERVER) ?: BuildConfig.DEFAULT_SERVER)
    }
    val clientId = remember {
        prefs.getString("device", null) ?: UUID.randomUUID().toString().replace("-", "").also {
            prefs.edit().putString("device", it).apply()
        }
    }

    var screen by remember { mutableStateOf(Screen.Analyze) }
    var showServerDialog by remember { mutableStateOf(false) }
    var checkedServer by remember { mutableStateOf(false) }

    var article by remember { mutableStateOf("") }
    var sourceName by remember { mutableStateOf("") }
    var documentLabel by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<Analysis?>(null) }

    // On the first open, check the server. If it does not answer, show the reason
    // and open the server settings, so the user does not have to guess.
    LaunchedEffect(Unit) {
        if (checkedServer) return@LaunchedEffect
        checkedServer = true
        val problem = withContext(Dispatchers.IO) {
            try {
                Api.health(server)
                null
            } catch (e: Exception) {
                e.message ?: "The server did not answer."
            }
        }
        if (problem != null) {
            error = problem
            showServerDialog = true
        }
    }

    fun saveServer(value: String) {
        val clean = value.trim().trimEnd('/')
        if (clean.startsWith("http://") || clean.startsWith("https://")) {
            server = clean
            prefs.edit().putString("server", clean).apply()
        }
    }

    Scaffold(
        containerColor = Palette.Paper,
        bottomBar = {
            NavigationBar(containerColor = Palette.Panel, tonalElevation = 0.dp) {
                val items = listOf(
                    Triple(Screen.Analyze, "Analyze", Icons.Filled.Home),
                    Triple(Screen.History, "History", Icons.Filled.List),
                    Triple(Screen.About, "About", Icons.Filled.Info),
                )
                items.forEach { (target, label, icon) ->
                    NavigationBarItem(
                        selected = screen == target,
                        onClick = {
                            screen = target
                            if (target == Screen.Analyze) result = null
                        },
                        icon = { Icon(icon, contentDescription = null) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Palette.Green,
                            selectedTextColor = Palette.Green,
                            indicatorColor = Palette.Ok,
                            unselectedIconColor = Palette.Muted,
                            unselectedTextColor = Palette.Muted,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            AppHeader(server = server, onSettings = { showServerDialog = true })

            when (screen) {
                Screen.Analyze -> {
                    if (result != null) {
                        ResultScreen(
                            analysis = result!!,
                            articleText = article,
                            server = server,
                            clientId = clientId,
                            onBack = { result = null },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        AnalyzeScreen(
                            server = server,
                            clientId = clientId,
                            onOpenSettings = { showServerDialog = true },
                            article = article,
                            onArticle = { article = it },
                            sourceName = sourceName,
                            onSourceName = { sourceName = it },
                            documentLabel = documentLabel,
                            onDocumentLabel = { documentLabel = it },
                            loading = loading,
                            onLoading = { loading = it },
                            error = error,
                            onError = { error = it },
                            status = status,
                            onStatus = { status = it },
                            onResult = { result = it },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                Screen.History -> HistoryScreen(
                    server = server,
                    clientId = clientId,
                    onOpen = { id ->
                        scope.launch {
                            loading = true
                            error = null
                            try {
                                val data = withContext(Dispatchers.IO) {
                                    Api.historyItem(server, clientId, id)
                                }
                                result = data
                                screen = Screen.Analyze
                            } catch (e: Exception) {
                                screen = Screen.History
                            } finally {
                                loading = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )

                Screen.About -> AboutScreen(modifier = Modifier.fillMaxSize())
            }
        }
    }

    if (showServerDialog) {
        ServerDialog(
            current = server,
            onDismiss = { showServerDialog = false },
            onSave = {
                saveServer(it)
                showServerDialog = false
            },
        )
    }
}

/* ---------------- Header ---------------- */

@Composable
internal fun AppHeader(server: String, onSettings: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Palette.Paper)
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LogoMark()
            Spacer(Modifier.width(9.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("NewsLens", fontFamily = FontFamily.Serif, fontSize = 20.sp, color = Palette.Ink)
                Text(
                    server.replace("https://", "").replace("http://", ""),
                    fontSize = 10.sp,
                    color = Palette.Muted,
                    maxLines = 1,
                )
            }
            IconButton(onClick = onSettings) {
                Icon(Icons.Filled.Settings, contentDescription = "Server settings", tint = Palette.Muted)
            }
        }
        HorizontalDivider(color = Palette.Line)
    }
}

@Composable
internal fun LogoMark() {
    Canvas(modifier = Modifier.size(34.dp)) {
        drawRoundRect(
            color = Palette.Green,
            size = size,
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * 0.24f),
        )
        val w = size.width
        val stroke = w * 0.075f
        // Mast of the lens.
        drawLine(
            color = Palette.Paper,
            start = Offset(w * 0.40f, w * 0.30f),
            end = Offset(w * 0.40f, w * 0.70f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        // Arc on the right.
        drawArc(
            color = Palette.Paper,
            startAngle = -90f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.40f, w * 0.30f),
            size = Size(w * 0.24f, w * 0.40f),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        drawCircle(
            color = Palette.Amber,
            radius = w * 0.085f,
            center = Offset(w * 0.68f, w * 0.68f),
        )
    }
}

/* ---------------- Analyze ---------------- */

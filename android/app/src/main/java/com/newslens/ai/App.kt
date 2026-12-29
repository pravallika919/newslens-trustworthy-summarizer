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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.geometry.CornerRadius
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

private enum class Screen { Analyze, History, About }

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

    var article by remember { mutableStateOf("") }
    var sourceName by remember { mutableStateOf("") }
    var documentLabel by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<Analysis?>(null) }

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
                            indicatorColor = Palette.OkBg,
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
                            onBack = { result = null },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        AnalyzeScreen(
                            server = server,
                            clientId = clientId,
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
private fun AppHeader(server: String, onSettings: () -> Unit) {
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
private fun LogoMark() {
    Canvas(modifier = Modifier.size(34.dp)) {
        drawRoundRect(
            color = Palette.Green,
            size = size,
            cornerRadius = CornerRadius(size.width * 0.24f),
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

@Composable
private fun AnalyzeScreen(
    server: String,
    clientId: String,
    article: String,
    onArticle: (String) -> Unit,
    sourceName: String,
    onSourceName: (String) -> Unit,
    documentLabel: String?,
    onDocumentLabel: (String?) -> Unit,
    loading: Boolean,
    onLoading: (Boolean) -> Unit,
    error: String?,
    onError: (String?) -> Unit,
    status: String?,
    onStatus: (String?) -> Unit,
    onResult: (Analysis) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var progressText by remember { mutableStateOf("Reading the document…") }

    fun readDocument(uri: Uri) {
        scope.launch {
            onError(null)
            onStatus(null)
            onLoading(true)
            progressText = "Reading the document…"
            try {
                val payload = withContext(Dispatchers.IO) {
                    val name = queryName(context, uri) ?: "document"
                    val mime = context.contentResolver.getType(uri) ?: ""
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw ApiException("This file could not be opened.")
                    if (bytes.size > 10 * 1024 * 1024) {
                        throw ApiException("This file is larger than 10 MB.")
                    }
                    Triple(name, mime, bytes)
                }
                progressText = "Taking the text out of the file…"
                val extracted = withContext(Dispatchers.IO) {
                    Api.extract(server, payload.first, payload.second, payload.third)
                }
                onArticle(extracted.text)
                onSourceName(extracted.filename)
                onDocumentLabel(
                    buildString {
                        append(extracted.kind.uppercase())
                        if (extracted.pages > 0) append(" · ${extracted.pages} pages")
                        append(" · ${extracted.words} words")
                    },
                )
                onStatus("Text extracted. Check the text below, then summarize.")
            } catch (e: Exception) {
                onDocumentLabel(null)
                onError(e.message ?: "The file could not be read.")
            } finally {
                onLoading(false)
            }
        }
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) readDocument(uri) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(
                "Check a summary against the article it came from.",
                style = MaterialTheme.typography.headlineLarge,
                color = Palette.Ink,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "The app writes a summary, finds the exact source sentences and checks each statement. " +
                    "It checks the summary against your article. It does not check whether the news is true.",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Muted,
            )
        }

        item {
            Panel {
                SectionHead("1 · Upload the article", "PDF · DOCX · TXT")
                Spacer(Modifier.height(10.dp))
                Surface(
                    color = Color(0xFFFBF8F0),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Palette.Line, RoundedCornerShape(10.dp))
                        .clickable(enabled = !loading) {
                            picker.launch(
                                arrayOf(
                                    "application/pdf",
                                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                    "text/plain",
                                ),
                            )
                        },
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "Choose a document",
                            style = MaterialTheme.typography.titleMedium,
                            color = Palette.Green2,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Files up to 10 MB. Text is read in memory and no file copy is kept.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Palette.Muted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                if (documentLabel != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFFBF8F0), RoundedCornerShape(9.dp))
                            .border(1.dp, Palette.Line, RoundedCornerShape(9.dp))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                sourceName.ifBlank { "Document" },
                                style = MaterialTheme.typography.titleMedium,
                                color = Palette.Ink,
                            )
                            Text(documentLabel ?: "", fontSize = 12.sp, color = Palette.Muted)
                        }
                        TextButton(onClick = {
                            onDocumentLabel(null)
                            onSourceName("")
                            onArticle("")
                            onStatus(null)
                        }) {
                            Text("Remove", color = Palette.Muted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HorizontalDivider(modifier = Modifier.weight(1f), color = Palette.Line)
                Text(
                    "  or paste the text  ",
                    fontSize = 11.sp,
                    color = Palette.Muted,
                    letterSpacing = 0.8.sp,
                )
                HorizontalDivider(modifier = Modifier.weight(1f), color = Palette.Line)
            }
        }

        item {
            Panel {
                SectionHead("2 · Paste article text", "Optional")
                Spacer(Modifier.height(6.dp))
                Text(
                    "Use this to check only one part of an article.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.Muted,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = article,
                    onValueChange = { onArticle(it) },
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    placeholder = {
                        Text(
                            "Paste at least 120 characters. Paste the whole article or one section.",
                            fontSize = 14.sp,
                            color = Palette.Muted,
                        )
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = fieldColors(),
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${article.trim().split(Regex("\\s+")).count { it.isNotBlank() }} words",
                        fontSize = 12.sp,
                        color = Palette.Muted,
                    )
                    TextButton(onClick = {
                        onArticle("")
                        onSourceName("")
                        onDocumentLabel(null)
                        onStatus(null)
                        onError(null)
                    }) {
                        Text("Clear", color = Palette.Muted, fontSize = 12.sp)
                    }
                }
            }
        }

        item {
            if (error != null) {
                Surface(
                    color = Palette.RedBg,
                    shape = RoundedCornerShape(9.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        error,
                        modifier = Modifier.padding(11.dp),
                        color = Palette.Red,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.height(10.dp))
            }

            Button(
                onClick = {
                    if (article.trim().length < 120) {
                        onError("Add more text. You need at least 120 characters.")
                        return@Button
                    }
                    scope.launch {
                        onError(null)
                        onStatus(null)
                        onLoading(true)
                        progressText = "Writing the summary, then checking each claim…"
                        try {
                            val data = withContext(Dispatchers.IO) {
                                Api.analyze(
                                    server,
                                    article.trim(),
                                    sourceName.ifBlank { "Pasted text" },
                                    clientId,
                                )
                            }
                            onResult(data)
                        } catch (e: Exception) {
                            onError(e.message ?: "The analysis failed. Try again.")
                        } finally {
                            onLoading(false)
                        }
                    }
                },
                enabled = !loading,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Palette.Green,
                    contentColor = Color(0xFFFFFDF8),
                ),
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = Color(0xFFFFFDF8),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    if (loading) "Working…" else "Summarize and check",
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            if (loading) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = Palette.Green2,
                    trackColor = Palette.Line,
                )
                Spacer(Modifier.height(6.dp))
                Text(progressText, fontSize = 12.sp, color = Palette.Muted)
                Text(
                    "The first run loads the models. This can take a few minutes.",
                    fontSize = 12.sp,
                    color = Palette.Muted,
                )
            }

            if (status != null && !loading) {
                Spacer(Modifier.height(8.dp))
                Text(status, fontSize = 13.sp, color = Palette.Muted)
            }
        }

        item {
            Text(
                "Your text is sent to this server for analysis. Saved results stay in this device's history until you delete them.",
                fontSize = 11.sp,
                color = Palette.Muted,
            )
        }
    }
}

@Composable
private fun fieldColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Palette.Green2,
    unfocusedBorderColor = Palette.Line,
    focusedContainerColor = Color.White,
    unfocusedContainerColor = Color(0xFFFBF8F0),
    cursorColor = Palette.Green2,
    focusedTextColor = Palette.Ink,
    unfocusedTextColor = Palette.Ink,
)

/* ---------------- Answer ---------------- */

@Composable
private fun ResultScreen(analysis: Analysis, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back to input", tint = Palette.Ink)
                }
                Text(
                    "Result",
                    style = MaterialTheme.typography.headlineSmall,
                    color = Palette.Ink,
                )
            }
        }

        item {
            Panel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Label("SUMMARY")
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(analysis.summary))
                        copied = true
                    }) {
                        Text(if (copied) "Copied" else "Copy", color = Palette.Green2, fontSize = 12.sp)
                    }
                }
                Text(
                    analysis.summary,
                    fontFamily = FontFamily.Serif,
                    fontSize = 19.sp,
                    lineHeight = 28.sp,
                    color = Palette.Ink,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    listOfNotNull(
                        analysis.sourceName.ifBlank { "Pasted text" },
                        analysis.summaryReadingTime.takeIf { it.isNotBlank() }?.let { "Summary: $it read" },
                        analysis.articleReadingTime.takeIf { it.isNotBlank() }?.let { "Article: $it read" },
                    ).joinToString("  ·  "),
                    fontSize = 11.sp,
                    color = Palette.Muted,
                )
            }
        }

        item {
            Panel {
                Label("TRUST SCORE")
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TrustGauge(analysis.trust.score)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                analysis.trust.score >= 80 -> "High trust"
                                analysis.trust.score >= 50 -> "Medium trust"
                                else -> "Low trust"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = Palette.Ink,
                        )
                        Text(
                            "Consistency with the supplied article. This is not a check that the news is true.",
                            fontSize = 12.sp,
                            color = Palette.Muted,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                analysis.trust.reasons.forEach { reason ->
                    Row(modifier = Modifier.padding(vertical = 5.dp)) {
                        Text("•  ", color = Palette.Green2)
                        Text(reason, fontSize = 13.sp, color = Color(0xFF2C3A34))
                    }
                }
            }
        }

        item {
            Label("SUMMARY STATEMENTS · ${analysis.claims.size} CHECKED")
        }

        items(analysis.claims) { claim ->
            ClaimCard(claim)
        }

        if (analysis.missing.isNotEmpty()) {
            item {
                Panel {
                    Label("FACTS LEFT OUT")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "These source sentences hold numbers, dates or names that are not close to any summary statement.",
                        fontSize = 12.sp,
                        color = Palette.Muted,
                    )
                    Spacer(Modifier.height(10.dp))
                    analysis.missing.forEach { miss ->
                        Row(modifier = Modifier.padding(bottom = 10.dp)) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(44.dp)
                                    .background(Palette.Amber, RoundedCornerShape(2.dp)),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(miss.text, fontSize = 13.sp, color = Color(0xFF2C3A34))
                                Text(
                                    miss.facts.joinToString(" · "),
                                    fontSize = 11.sp,
                                    color = Palette.Amber,
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                "The score follows one formula: 70 × supported share + 30 × evidence share − 15 per contradicted claim. " +
                    "It is a project measure, not a published standard.",
                fontSize = 11.sp,
                color = Palette.Muted,
            )
        }
    }
}

@Composable
private fun ClaimCard(claim: Claim) {
    val (label, color, background) = when (claim.verdict) {
        "supported" -> Triple("Supported", Palette.Ok, Palette.OkBg)
        "contradicted" -> Triple("Contradicted", Palette.Red, Palette.RedBg)
        else -> Triple("Not supported", Palette.Amber, Palette.AmberBg)
    }

    Panel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(claim.id, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Palette.Muted)
            Surface(color = background, shape = RoundedCornerShape(20.dp)) {
                Text(
                    label,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    color = color,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            claim.text,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 22.sp,
            color = Palette.Ink,
        )

        if (claim.evidence.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("SOURCE EVIDENCE", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Palette.Muted)
            claim.evidence.forEach { item ->
                EvidenceRow(item, contradicts = false)
            }
        }

        if (claim.contradicted.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("CONTRADICTED BY", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Palette.Muted)
            claim.contradicted.forEach { item ->
                EvidenceRow(item, contradicts = true)
            }
        }

        if (claim.verdict == "unsupported") {
            Spacer(Modifier.height(8.dp))
            Surface(color = Palette.AmberBg, shape = RoundedCornerShape(8.dp)) {
                Text(
                    "No source sentence supports this statement. Read the article before you trust it.",
                    modifier = Modifier.padding(9.dp),
                    fontSize = 12.sp,
                    color = Color(0xFF7A4F0D),
                )
            }
        }
    }
}

@Composable
private fun EvidenceRow(item: Evidence, contradicts: Boolean) {
    val accent = if (contradicts) Palette.Red else Palette.Ok
    Row(modifier = Modifier.padding(top = 8.dp)) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(40.dp)
                .background(accent, RoundedCornerShape(2.dp)),
        )
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                AnnotatedString("${item.sentenceId}  ${item.text}"),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = Color(0xFF2C3A34),
            )
            Text(
                "${if (contradicts) "contradicts" else "supports"} the claim · confidence " +
                    "${(item.confidence * 100).toInt()}% · similarity ${(item.similarity * 100).toInt()}%",
                fontSize = 10.sp,
                color = Palette.Muted,
            )
        }
    }
}

@Composable
private fun TrustGauge(score: Int) {
    val color = when {
        score >= 80 -> Palette.Ok
        score >= 50 -> Palette.Amber
        else -> Palette.Red
    }
    Box(contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(92.dp)) {
            val stroke = 8.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = Color(0xFFEBE5D8),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke),
            )
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 360f * (score.coerceIn(0, 100) / 100f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$score", fontFamily = FontFamily.Serif, fontSize = 26.sp, color = Palette.Ink)
            Text("/ 100", fontSize = 9.sp, color = Palette.Muted)
        }
    }
}

/* ---------------- History ---------------- */

@Composable
private fun HistoryScreen(
    server: String,
    clientId: String,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<HistoryItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(reload, server) {
        error = null
        try {
            items = withContext(Dispatchers.IO) { Api.history(server, clientId) }
        } catch (e: Exception) {
            error = e.message ?: "Could not load history."
            items = emptyList()
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text("History", style = MaterialTheme.typography.headlineLarge, color = Palette.Ink)
            Spacer(Modifier.height(4.dp))
            Text(
                "Saved analyses from this device. No name or email is stored.",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Muted,
            )
        }

        if (error != null) {
            item {
                Surface(color = Palette.RedBg, shape = RoundedCornerShape(9.dp)) {
                    Text(
                        error!!,
                        modifier = Modifier.padding(11.dp),
                        color = Palette.Red,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        when {
            items == null -> item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Palette.Green2, strokeWidth = 2.dp)
                }
            }

            items!!.isEmpty() -> item {
                Panel {
                    Text("Nothing saved yet", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Run an analysis and it appears here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Palette.Muted,
                    )
                }
            }

            else -> items(items!!) { item ->
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onOpen(item.id) },
                        ) {
                            Text(
                                item.title.ifBlank { "Untitled analysis" },
                                fontFamily = FontFamily.Serif,
                                fontSize = 16.sp,
                                color = Palette.Ink,
                                maxLines = 2,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                "${item.sourceName.ifBlank { "Pasted text" }} · ${formatDate(item.createdAt)} · ${item.claimCount} claims",
                                fontSize = 11.sp,
                                color = Palette.Muted,
                                maxLines = 2,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = when {
                                item.trustScore >= 80 -> Palette.OkBg
                                item.trustScore >= 50 -> Palette.AmberBg
                                else -> Palette.RedBg
                            },
                            shape = RoundedCornerShape(20.dp),
                        ) {
                            Text(
                                "${item.trustScore}/100",
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    item.trustScore >= 80 -> Palette.Ok
                                    item.trustScore >= 50 -> Palette.Amber
                                    else -> Palette.Red
                                },
                            )
                        }
                        IconButton(onClick = {
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        Api.deleteHistory(server, clientId, item.id)
                                    }
                                    reload += 1
                                } catch (e: Exception) {
                                    error = e.message ?: "Could not delete this summary."
                                }
                            }
                        }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = "Delete this summary",
                                tint = Palette.Muted,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/* ---------------- About ---------------- */

@Composable
private fun AboutScreen(modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("How the check works", style = MaterialTheme.typography.headlineLarge, color = Palette.Ink)
            Spacer(Modifier.height(4.dp))
            Text(
                "Every verdict and number comes from three models on the server. Nothing is simulated.",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Muted,
            )
        }

        item {
            Panel {
                Text("1 · Read the article", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Text comes from a PDF, DOCX or TXT file, or from pasted text. The article is split into numbered sentences: S1, S2, S3…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF34423C),
                )
            }
        }
        item {
            Panel {
                Text("2 · Write the summary", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                Spacer(Modifier.height(4.dp))
                Text(
                    "BART writes an abstractive summary, not a copy of source sentences. Each summary sentence becomes one claim.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF34423C),
                )
            }
        }
        item {
            Panel {
                Text("3 · Find the evidence", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                Spacer(Modifier.height(4.dp))
                Text(
                    "SBERT turns the claim and every source sentence into vectors. The three closest sentences become candidates. Only real source sentences are shown.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF34423C),
                )
            }
        }
        item {
            Panel {
                Text("4 · Check each claim", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                Spacer(Modifier.height(4.dp))
                Text(
                    "An NLI model reads each pair of source sentence and claim. It labels the pair supported, contradicted or neutral. A label counts only when the model is at least 50% sure.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF34423C),
                )
            }
        }
        item {
            Panel {
                Text("5 · Trust score", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                Spacer(Modifier.height(6.dp))
                Text(
                    "score = 70 × supported share\n+ 30 × evidence share\n− 15 per contradicted claim\nclamped to 0–100",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = Palette.Green,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFF2ECDF), RoundedCornerShape(8.dp))
                        .padding(10.dp),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "The score always appears with written reasons, so you can see where the points came from.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF34423C),
                )
            }
        }
        item {
            Panel {
                Text("What it does not do", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
                Spacer(Modifier.height(4.dp))
                Text(
                    "It does not check whether the article is true. If the article is wrong, a matching summary still scores high. Use the source sentences to judge the article itself.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF34423C),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Known limits: a fact split over two sentences can be labelled neutral; a small NLI model can misread unusual wording; long articles are cut at the summarizer limit; the trust score is a project formula, not a published standard.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.Muted,
                )
            }
        }
        item {
            Text(
                "NewsLens AI · GITAM University capstone project\nS. Pravallika · P. Nishanth · V. Sampath · Guide: Mr. Gunti Spandan",
                fontSize = 11.sp,
                color = Palette.Muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
        }
    }
}

/* ---------------- Small parts ---------------- */

@Composable
private fun Panel(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(
        color = Palette.Panel,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Palette.Line, RoundedCornerShape(12.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp), content = content)
    }
}

@Composable
private fun SectionHead(title: String, tag: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Ink)
        Text(tag, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Palette.Muted, letterSpacing = 0.6.sp)
    }
}

@Composable
private fun Label(text: String) {
    Text(text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Palette.Muted, letterSpacing = 1.sp)
}

@Composable
private fun ServerDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var value by remember { mutableStateOf(current) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Panel,
        title = { Text("Server address", fontFamily = FontFamily.Serif, color = Palette.Ink) },
        text = {
            Column {
                Text(
                    "The app sends each article to this server. Use the address shown in your deployment.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.Muted,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = fieldColors(),
                )
                if (testResult != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(testResult!!, fontSize = 12.sp, color = Palette.Muted)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    scope.launch {
                        testing = true
                        testResult = try {
                            val ok = withContext(Dispatchers.IO) { Api.health(value) }
                            if (ok) "The server answered." else "The server did not answer with OK."
                        } catch (e: Exception) {
                            "No connection: ${e.message}"
                        } finally {
                            testing = false
                        }
                    }
                },
                enabled = !testing,
            ) {
                Text(if (testing) "Testing…" else "Test", color = Palette.Green2)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text("Cancel", color = Palette.Muted) }
                TextButton(onClick = { onSave(value) }) { Text("Save", color = Palette.Green2) }
            }
        },
    )
}

/* ---------------- Helpers ---------------- */

private fun queryName(context: Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    } catch (e: Exception) {
        null
    }
}

private fun formatDate(seconds: Long): String {
    if (seconds <= 0L) return ""
    val format = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault())
    return format.format(Date(seconds * 1000))
}

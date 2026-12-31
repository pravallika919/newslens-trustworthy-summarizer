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

@Composable
internal fun ResultScreen(
    analysis: Analysis,
    articleText: String,
    server: String,
    clientId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    var fact by remember(analysis.id) { mutableStateOf(analysis.factCheck) }
    var factLoading by remember(analysis.id) { mutableStateOf(false) }
    var factError by remember(analysis.id) { mutableStateOf<String?>(null) }
    var factAttempt by remember { mutableStateOf(0) }

    // Start the second stage as soon as the summary result is on screen.
    LaunchedEffect(analysis.id, factAttempt) {
        if (fact != null || articleText.isBlank()) return@LaunchedEffect
        factLoading = true
        factError = null
        try {
            fact = withContext(Dispatchers.IO) {
                Api.factCheck(server, articleText, clientId, analysis.id)
            }
        } catch (e: Exception) {
            factError = e.message ?: "The fact check failed."
        } finally {
            factLoading = false
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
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
            StageHeader(
                number = 1,
                title = "Summary Accuracy Verification",
                question = "Does the generated summary correctly represent the supplied news article?",
                note = "This stage compares the summary with your article only. It does not check whether the news is true.",
                amber = false,
            )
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

        /* -------- Stage 2: independent news fact verification -------- */

        item {
            HorizontalDivider(color = Palette.Line, thickness = 2.dp)
            Spacer(Modifier.height(4.dp))
            StageHeader(
                number = 2,
                title = "Independent News Fact Verification",
                question = "Are the factual claims in the original news article supported by independent and credible external evidence?",
                note = "This stage checks the article itself against outside sources. It is separate from the summary trust score.",
                amber = true,
            )
        }

        when {
            factLoading -> item {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = Palette.Green2,
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Searching independent sources for the article's factual claims…",
                            fontSize = 13.sp,
                            color = Palette.Muted,
                        )
                    }
                }
            }

            factError != null -> item {
                Panel {
                    Surface(color = Palette.RedBg, shape = RoundedCornerShape(9.dp)) {
                        Text(
                            factError!!,
                            modifier = Modifier.padding(10.dp),
                            fontSize = 13.sp,
                            color = Palette.Red,
                        )
                    }
                    TextButton(onClick = { factAttempt += 1 }) {
                        Text("Try the fact check again", color = Palette.Green2)
                    }
                }
            }

            fact == null -> item {
                Panel {
                    Text(
                        "Open the article again to run the fact check.",
                        fontSize = 13.sp,
                        color = Palette.Muted,
                    )
                }
            }

            !fact!!.available -> item {
                Panel {
                    Surface(color = Palette.AmberBg, shape = RoundedCornerShape(9.dp)) {
                        Text(
                            fact!!.message.ifBlank { "External search is not available now." },
                            modifier = Modifier.padding(10.dp),
                            fontSize = 13.sp,
                            color = Color(0xFF7A4F0D),
                        )
                    }
                    if (fact!!.errors.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(fact!!.errors.joinToString("\n"), fontSize = 11.sp, color = Palette.Muted)
                    }
                }
            }

            else -> {
                val report = fact!!
                item {
                    Panel {
                        Text(
                            "${report.total} factual claim(s) were taken from the article and checked against outside sources.",
                            fontSize = 12.sp,
                            color = Palette.Muted,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FactCount("Verified", report.verified, Palette.Ok, Palette.OkBg, Modifier.weight(1f))
                            FactCount("Contradicted", report.contradicted, Palette.Red, Palette.RedBg, Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FactCount("Conflicting", report.conflicting, Palette.Amber, Palette.AmberBg, Modifier.weight(1f))
                            FactCount("Insufficient", report.insufficient, Palette.Muted, Color(0xFFEEEBE2), Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Sources: ${report.providers.joinToString(", ")} · ${report.evidenceSources} evidence page(s)",
                            fontSize = 11.sp,
                            color = Palette.Muted,
                        )
                        Text(
                            report.corroboration?.let {
                                "Corroboration: $it% of claims verified by independent sources. This is not a truth guarantee."
                            } ?: "No claim had enough usable evidence for a corroboration figure. No score is invented.",
                            fontSize = 11.sp,
                            color = Palette.Muted,
                        )
                        if (report.errors.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Some search services did not answer: ${report.errors.joinToString("; ")}",
                                fontSize = 11.sp,
                                color = Palette.Muted,
                            )
                        }
                    }
                }

                items(report.claims) { claim ->
                    FactClaimCard(claim)
                }

                item {
                    Text(report.method, fontSize = 11.sp, color = Palette.Muted)
                }
            }
        }
    }
}

@Composable
internal fun StageHeader(
    number: Int,
    title: String,
    question: String,
    note: String,
    amber: Boolean,
) {
    Column {
        Surface(
            color = if (amber) Palette.Amber else Palette.Green,
            shape = RoundedCornerShape(20.dp),
        ) {
            Text(
                "STAGE $number",
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                color = Color(0xFFFFFDF8),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(title, fontFamily = FontFamily.Serif, fontSize = 21.sp, lineHeight = 27.sp, color = Palette.Ink)
        Spacer(Modifier.height(4.dp))
        Text(question, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Palette.Ink)
        Spacer(Modifier.height(3.dp))
        Text(note, fontSize = 11.sp, color = Palette.Muted)
    }
}

@Composable
internal fun FactCount(
    label: String,
    value: Int,
    color: Color,
    background: Color,
    modifier: Modifier = Modifier,
) {
    Surface(color = background, shape = RoundedCornerShape(9.dp), modifier = modifier) {
        Column(modifier = Modifier.padding(9.dp)) {
            Text("$value", fontFamily = FontFamily.Serif, fontSize = 20.sp, color = color)
            Text(label, fontSize = 10.sp, color = Palette.Muted)
        }
    }
}

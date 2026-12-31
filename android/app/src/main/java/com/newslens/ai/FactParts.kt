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
internal fun FactClaimCard(claim: ArticleClaim) {
    var open by remember(claim.id) { mutableStateOf(claim.status != "verified") }
    val (color, background) = when (claim.status) {
        "verified" -> Palette.Ok to Palette.OkBg
        "contradicted" -> Palette.Red to Palette.RedBg
        "conflicting" -> Palette.Amber to Palette.AmberBg
        else -> Palette.Muted to Color(0xFFEEEBE2)
    }
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current

    Panel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${claim.id} · ${claim.sentenceId}",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Palette.Muted,
            )
            Surface(color = background, shape = RoundedCornerShape(20.dp)) {
                Text(
                    claim.statusLabel,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    color = color,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(claim.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp, color = Palette.Ink)
        if (claim.checkText.isNotBlank() && claim.checkText != claim.text) {
            Spacer(Modifier.height(4.dp))
            Text("Checked as: ${claim.checkText}", fontSize = 11.sp, color = Palette.Muted)
        }
        Spacer(Modifier.height(6.dp))
        Text(claim.reason, fontSize = 13.sp, lineHeight = 19.sp, color = Color(0xFF2C3A34))
        Spacer(Modifier.height(4.dp))
        Text(
            "${claim.independentSources} independent source(s) · ${claim.sourcesChecked} result(s) reviewed",
            fontSize = 10.sp,
            color = Palette.Muted,
        )

        if (claim.evidence.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = { open = !open }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                Text(
                    if (open) "Hide evidence" else "Show ${claim.evidence.size} evidence passage(s)",
                    color = Palette.Green2,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (open) {
                claim.evidence.forEach { item ->
                    FactSourceRow(item, onOpen = { if (item.url.isNotBlank()) uriHandler.openUri(item.url) })
                }
            }
        } else {
            Spacer(Modifier.height(6.dp))
            Text("No usable evidence passage was found for this claim.", fontSize = 12.sp, color = Palette.Muted)
        }

        if (claim.duplicates.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                "${claim.duplicates.size} report(s) not counted as independent",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Palette.Muted,
            )
            claim.duplicates.forEach { dup ->
                Text(
                    "• ${dup.title.ifBlank { dup.publisher }} — ${dup.publisher} (${dup.reason.ifBlank { "duplicate" }})",
                    fontSize = 11.sp,
                    color = Palette.Muted,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clickable { if (dup.url.isNotBlank()) uriHandler.openUri(dup.url) },
                )
            }
        }
    }
}

@Composable
internal fun FactSourceRow(item: FactSource, onOpen: () -> Unit) {
    val accent = when (item.relation) {
        "supports" -> Palette.Ok
        "contradicts" -> Palette.Red
        else -> Palette.Line
    }
    Row(modifier = Modifier.padding(top = 10.dp)) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(56.dp)
                .background(accent, RoundedCornerShape(2.dp)),
        )
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                item.title.ifBlank { item.publisher },
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Palette.Green2,
                modifier = Modifier.clickable(onClick = onOpen),
            )
            Text(
                listOfNotNull(
                    item.publisher,
                    item.publishedAt ?: "date not given",
                    "credibility: ${item.credibility.label}",
                    "confidence ${(item.confidence * 100).toInt()}%",
                ).joinToString(" · "),
                fontSize = 10.sp,
                color = Palette.Muted,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                "“${item.excerpt}”",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = Color(0xFF2C3A34),
            )
        }
    }
}

@Composable
internal fun ClaimCard(claim: Claim) {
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
internal fun EvidenceRow(item: Evidence, contradicts: Boolean) {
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
                buildAnnotatedString(item.sentenceId, item.text),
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

internal fun buildAnnotatedString(id: String, text: String): AnnotatedString = AnnotatedString("$id  $text")

@Composable
internal fun TrustGauge(score: Int) {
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

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package tw.vic.audiocutter

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.roundToLong

@Composable
fun MainScreen(vm: MainViewModel) {
    val context = LocalContext.current

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.open(uri)
    }
    val saveAs = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/mpeg")
    ) { uri -> if (uri != null) vm.saveToDocument(uri) }

    val pick = { picker.launch(arrayOf("video/*", "audio/*")) }

    val view = LocalView.current
    DisposableEffect(vm.exporting) {
        view.keepScreenOn = vm.exporting
        onDispose { view.keepScreenOn = false }
    }

    Scaffold(containerColor = Palette.Ink) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Header()

            vm.error?.let { msg -> ErrorCard(msg) { vm.error = null } }

            val src = vm.source
            if (src == null) {
                EmptyState(loading = vm.loading, onPick = pick)
            } else {
                SourceCard(src, enabled = !vm.exporting, onChange = pick)
                RangeCard(vm, src)
                PlayerCard(vm)
                OutputCard(vm, onSave = vm::saveToMusic, onSaveAs = {
                    saveAs.launch(MediaTools.sanitizeFileName(vm.fileName) + ".mp3")
                })
                vm.result?.let { res ->
                    ResultCard(
                        res,
                        onPlay = {
                            val i = Intent(Intent.ACTION_VIEW).setDataAndType(res.uri, "audio/mpeg")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            try { context.startActivity(i) } catch (_: ActivityNotFoundException) {
                                Toast.makeText(context, "找不到可播放 MP3 的 App", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onShare = {
                            val i = Intent(Intent.ACTION_SEND).setType("audio/mpeg")
                                .putExtra(Intent.EXTRA_STREAM, res.uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            context.startActivity(Intent.createChooser(i, "分享 MP3"))
                        },
                        onClose = vm::dismissResult,
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Header() {
    Column(Modifier.padding(top = 4.dp, bottom = 4.dp)) {
        Text("音軌擷取", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Palette.Text)
        Text("影片剝離音軌 · 試聽裁切 · 存成 MP3", fontSize = 13.sp, color = Palette.Dim)
    }
}

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Palette.Panel),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            content()
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontSize = 13.sp, color = Palette.Gold, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun ErrorCard(msg: String, onClose: () -> Unit) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF3A2224)),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(msg, color = Palette.Danger, modifier = Modifier.weight(1f), fontSize = 14.sp)
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "關閉", tint = Palette.Danger) }
        }
    }
}

@Composable
private fun EmptyState(loading: Boolean, onPick: () -> Unit) {
    Panel {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            WaveGlyph()
            if (loading) {
                CircularProgressIndicator()
                Text("讀取中…", color = Palette.Dim)
            } else {
                Button(onClick = onPick, contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp)) {
                    Text("選擇影片或音檔", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    "支援 MP4、MOV、MKV、3GP、M4A、AAC、WAV、FLAC、OGG、MP3…\n也可以從相簿或檔案 App 用「分享」傳到這裡",
                    color = Palette.Dim, fontSize = 12.sp, lineHeight = 18.sp,
                )
            }
        }
    }
}

@Composable
private fun WaveGlyph() {
    Canvas(Modifier.size(width = 120.dp, height = 48.dp)) {
        val bars = 15
        val w = size.width / (bars * 1.6f)
        for (i in 0 until bars) {
            val h = size.height * (0.25f + 0.75f * kotlin.math.abs(kotlin.math.sin(i * 0.9f)))
            val x = i * w * 1.6f
            drawRoundRect(
                color = if (i in 4..10) Palette.Teal else Palette.Line,
                topLeft = Offset(x, (size.height - h) / 2),
                size = Size(w, h),
                cornerRadius = CornerRadius(w / 2),
            )
        }
    }
}

@Composable
private fun SourceCard(src: SourceInfo, enabled: Boolean, onChange: () -> Unit) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(src.displayName, color = Palette.Text, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val ch = when (src.channels) { 1 -> "單聲道"; 2 -> "立體聲"; 0 -> ""; else -> "${src.channels} 聲道" }
                val sr = if (src.sampleRate > 0) "%.1f kHz".format(src.sampleRate / 1000f) else ""
                Text(
                    listOf(if (src.isVideo) "影片" else "音檔", fmtTime(src.durationMs), src.codecLabel, sr, ch)
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    color = Palette.Dim, fontSize = 12.sp,
                )
            }
            TextButton(onClick = onChange, enabled = enabled) { Text("換檔案") }
        }
    }
}

@Composable
private fun RangeCard(vm: MainViewModel, src: SourceInfo) {
    val dur = src.durationMs.coerceAtLeast(1L)
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("擷取範圍")
            Spacer(Modifier.weight(1f))
            if (vm.waveProgress < 1f) {
                Text("分析波形 ${(vm.waveProgress * 100).toInt()}%", color = Palette.Dim, fontSize = 11.sp)
            }
        }

        Waveform(
            peaks = vm.peaks,
            startFrac = vm.startMs.toFloat() / dur,
            endFrac = vm.endMs.toFloat() / dur,
            playFrac = vm.positionMs.toFloat() / dur,
            onSeek = { f -> vm.seekTo((f * dur).roundToLong()) },
        )

        RangeSlider(
            value = vm.startMs.toFloat()..vm.endMs.toFloat(),
            onValueChange = { r -> vm.setRange(r.start.roundToLong(), r.endInclusive.roundToLong()) },
            valueRange = 0f..dur.toFloat(),
            enabled = !vm.exporting,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TimeEditor(
                label = "起點",
                ms = vm.startMs,
                enabled = !vm.exporting,
                onCommit = vm::setStart,
                onHere = { vm.setStart(vm.positionMs) },
                modifier = Modifier.weight(1f),
            )
            TimeEditor(
                label = "終點",
                ms = vm.endMs,
                enabled = !vm.exporting,
                onCommit = vm::setEnd,
                onHere = { vm.setEnd(vm.positionMs) },
                modifier = Modifier.weight(1f),
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("擷取長度  ", color = Palette.Dim, fontSize = 13.sp)
            Text(fmtTime(vm.lengthMs), color = Palette.Teal, fontSize = 18.sp,
                fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = vm::resetRange, enabled = !vm.exporting) { Text("全選") }
        }
    }
}

@Composable
private fun Waveform(
    peaks: FloatArray?,
    startFrac: Float,
    endFrac: Float,
    playFrac: Float,
    onSeek: (Float) -> Unit,
) {
    val seek by rememberUpdatedState(onSeek)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(96.dp)
            .background(Palette.Ink, RoundedCornerShape(10.dp))
            .pointerInput(Unit) {
                detectTapGestures { o -> seek((o.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    seek((change.position.x / size.width).coerceIn(0f, 1f))
                }
            }
    ) {
        val w = size.width
        val h = size.height
        val mid = h / 2
        val sx = startFrac * w
        val ex = endFrac * w
        drawRect(Palette.Teal.copy(alpha = 0.10f), topLeft = Offset(sx, 0f), size = Size(max(1f, ex - sx), h))

        if (peaks != null) {
            val n = peaks.size
            val colW = w / n
            for (i in 0 until n) {
                val x = i * colW
                val amp = max(0.02f, peaks[i]) * (h * 0.46f)
                val inSel = x + colW / 2 in sx..ex
                drawRect(
                    color = if (inSel) Palette.Teal else Palette.Line,
                    topLeft = Offset(x, mid - amp),
                    size = Size(max(1f, colW * 0.7f), amp * 2),
                )
            }
        } else {
            drawLine(Palette.Line, Offset(0f, mid), Offset(w, mid), strokeWidth = 2f)
        }
        // selection edges
        drawLine(Palette.Gold, Offset(sx, 0f), Offset(sx, h), strokeWidth = 4f)
        drawLine(Palette.Gold, Offset(ex, 0f), Offset(ex, h), strokeWidth = 4f)
        // playhead
        val px = playFrac.coerceIn(0f, 1f) * w
        drawLine(Color.White, Offset(px, 0f), Offset(px, h), strokeWidth = 2f)
    }
}

@Composable
private fun TimeEditor(
    label: String,
    ms: Long,
    enabled: Boolean,
    onCommit: (Long) -> Long,
    onHere: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by remember { mutableStateOf(fmtTime(ms)) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    LaunchedEffect(ms) { if (!focused) text = fmtTime(ms) }

    fun commit() {
        val parsed = parseTime(text)
        text = if (parsed != null) fmtTime(onCommit(parsed)) else fmtTime(ms)
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(label) },
            singleLine = true,
            enabled = enabled,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commit(); focus.clearFocus() }),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { st ->
                    if (focused && !st.isFocused) commit()
                    focused = st.isFocused
                },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallChip("−0.1", enabled) { text = fmtTime(onCommit(ms - 100)) }
            SmallChip("+0.1", enabled) { text = fmtTime(onCommit(ms + 100)) }
            SmallChip("用播放點", enabled) { onHere() }
        }
    }
}

@Composable
private fun SmallChip(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .border(1.dp, Palette.Line, RoundedCornerShape(8.dp))
            .background(Palette.PanelHi, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Text(label, fontSize = 12.sp, color = if (enabled) Palette.Text else Palette.Dim)
    }
}

@Composable
private fun PlayerCard(vm: MainViewModel) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("試聽")
            Spacer(Modifier.weight(1f))
            Text(fmtTime(vm.positionMs), color = Palette.Text, fontFamily = FontFamily.Monospace)
        }
        val err = vm.playerError
        if (err != null) {
            Text(err, color = Palette.Dim, fontSize = 13.sp)
        } else {
            val ready = vm.playerReady && !vm.exporting
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = vm::togglePlay, enabled = ready) {
                    if (vm.isPlaying) {
                        Text("■  暫停")
                    } else {
                        Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("播放選取段")
                    }
                }
                FilledTonalButton(onClick = vm::playSelection, enabled = ready) { Text("從起點") }
                FilledTonalButton(onClick = vm::playEnding, enabled = ready) { Text("聽結尾 3 秒") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("循環播放選取段", color = Palette.Dim, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Switch(checked = vm.loop, onCheckedChange = { vm.loop = it })
            }
            Text("點或拖曳波形可移動播放點", color = Palette.Dim, fontSize = 11.sp)
        }
    }
}

@Composable
private fun OutputCard(vm: MainViewModel, onSave: () -> Unit, onSaveAs: () -> Unit) {
    Panel {
        SectionTitle("輸出")
        OutlinedTextField(
            value = vm.fileName,
            onValueChange = { vm.fileName = it },
            label = { Text("檔案名稱") },
            suffix = { Text(".mp3", color = Palette.Dim) },
            singleLine = true,
            enabled = !vm.exporting,
            modifier = Modifier.fillMaxWidth(),
        )
        Text("音質（位元率）", color = Palette.Dim, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (br in listOf(128, 192, 256, 320)) {
                FilterChip(
                    selected = vm.bitrate == br,
                    onClick = { vm.bitrate = br },
                    enabled = !vm.exporting,
                    label = { Text("$br") },
                )
            }
        }
        val estBytes = vm.bitrate * 1000L / 8 * vm.lengthMs / 1000
        Text(
            "約 ${fmtSize(estBytes)} · 存到「音樂 / 音軌擷取」資料夾",
            color = Palette.Dim, fontSize = 12.sp,
        )

        if (vm.exporting) {
            LinearProgressIndicator(
                progress = { vm.exportProgress },
                modifier = Modifier.fillMaxWidth().height(6.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("轉檔中 ${(vm.exportProgress * 100).toInt()}%", color = Palette.Text,
                    modifier = Modifier.weight(1f))
                OutlinedButton(onClick = vm::cancelExport) { Text("取消") }
            }
        } else {
            Button(
                onClick = onSave,
                enabled = vm.lengthMs > 0,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Palette.Gold, contentColor = Color(0xFF2A1E00)),
            ) {
                Text("存成 MP3", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = onSaveAs, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("另存到其他位置…")
            }
        }
    }
}

@Composable
private fun ResultCard(res: SaveResult, onPlay: () -> Unit, onShare: () -> Unit, onClose: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF173329)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Check, null, tint = Palette.Teal)
                Spacer(Modifier.width(8.dp))
                Text("已存檔", color = Palette.Teal, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "關閉", tint = Palette.Dim) }
            }
            Text(res.label, color = Palette.Text, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onPlay) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("播放")
                }
                FilledTonalButton(onClick = onShare) {
                    Icon(Icons.Filled.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("分享")
                }
            }
        }
    }
}

// ---------------- formatting ----------------

fun fmtTime(ms: Long): String {
    val t = ms.coerceAtLeast(0L)
    val tenths = (t % 1000) / 100
    val totalSec = t / 1000
    val s = totalSec % 60
    val m = (totalSec / 60) % 60
    val h = totalSec / 3600
    return if (h > 0) "%d:%02d:%02d.%d".format(h, m, s, tenths) else "%02d:%02d.%d".format(m, s, tenths)
}

/** Accepts "83.5", "1:23.4", "1:02:03.5" (also full-width colon). */
fun parseTime(raw: String): Long? {
    val parts = raw.trim().replace('：', ':').replace('，', '.').split(':')
    if (parts.isEmpty() || parts.size > 3) return null
    return try {
        var total = 0.0
        for (p in parts) total = total * 60 + (if (p.isBlank()) 0.0 else p.trim().toDouble())
        if (total < 0) null else (total * 1000).roundToLong()
    } catch (_: NumberFormatException) { null }
}

fun fmtSize(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "%d KB".format(bytes / 1_000)
    else -> "$bytes B"
}

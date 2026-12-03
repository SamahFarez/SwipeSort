package com.swipesort.app

import android.app.Activity
import android.media.MediaPlayer
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Lets the bottom buttons trigger the same fly-away animation as a swipe. */
private class ButtonTrigger {
    var fire: Dir? by mutableStateOf(null)
}
private val trigger = ButtonTrigger()

/** What a swipe direction does in this session: label, icon, colour. */
data class DirSpec(val label: String, val icon: ImageVector, val color: Color)

fun dirSpec(vm: MainViewModel, d: Dir): DirSpec? {
    if (!vm.canSwipe(d)) return null
    return when (vm.sessionMode) {
        SwipeMode.CLEAN -> when (d) {
            Dir.LEFT -> DirSpec("Delete", Icons.Default.DeleteOutline, Palette.Rose)
            Dir.RIGHT -> DirSpec("Keep", Icons.Default.Check, Palette.BlueDeep)
            Dir.UP -> DirSpec("Favourite", Icons.Default.Favorite, Palette.PinkDeep)
            Dir.DOWN -> DirSpec("Later", Icons.Default.Schedule, Palette.InkSoft)
        }
        SwipeMode.ORGANIZE -> when (d) {
            Dir.LEFT -> DirSpec(vm.left?.name ?: "", Icons.Default.Folder, Palette.BlueDeep)
            Dir.RIGHT -> DirSpec(vm.right?.name ?: "", Icons.Default.Folder, Palette.PinkDeep)
            Dir.UP -> DirSpec("Delete", Icons.Default.DeleteOutline, Palette.Rose)
            Dir.DOWN -> DirSpec("Skip", Icons.Default.Schedule, Palette.InkSoft)
        }
    }
}

@Composable
fun SwipeScreen(vm: MainViewModel) {
    val snackbar = remember { SnackbarHostState() }
    var confirmExit by remember { mutableStateOf(false) }

    // ---- writing changes to storage: one system request per stage ----
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        vm.onStageResult(res.resultCode == Activity.RESULT_OK)
    }
    LaunchedEffect(vm.commitStage) {
        if (vm.commitStage != CommitStage.IDLE) {
            val pi = runCatching { vm.requestForStage() }.getOrNull()
            if (pi == null) vm.onStageResult(true)
            else launcher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
        }
    }
    LaunchedEffect(vm.message) {
        vm.message?.let { snackbar.showSnackbar(it); vm.message = null }
    }

    BackHandler {
        if (vm.pendingCount > 0) confirmExit = true else vm.leaveSession()
    }

    val item = vm.current
    val done = item == null
    val busy = vm.commitStage != CommitStage.IDLE
    val specs = Dir.entries.associateWith { dirSpec(vm, it) }

    Box(Modifier.fillMaxSize().systemBarsPadding()) {
        Column(Modifier.fillMaxSize()) {
            TopBar(vm, done, busy, onBack = { if (vm.pendingCount > 0) confirmExit = true else vm.leaveSession() })

            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
                if (done) {
                    DoneView(vm)
                } else {
                    vm.next?.let { nxt ->
                        Box(
                            Modifier.fillMaxSize().scale(0.93f).offset(y = 14.dp)
                                .clip(RoundedCornerShape(34.dp))
                                .background(Color.White.copy(alpha = 0.6f))
                                .padding(6.dp)
                                .clip(RoundedCornerShape(28.dp))
                                .background(Palette.MediaBg)
                        ) {
                            AsyncImage(nxt.uri, null, Modifier.fillMaxSize().alpha(0.45f), contentScale = ContentScale.Crop)
                        }
                    }
                    SwipeCard(
                        item = item!!,
                        muted = vm.muted,
                        specs = specs,
                        badge = vm.groupLabels[item.id],
                        enabled = !busy,
                        onSwiped = vm::onDir,
                    )
                }
            }

            if (!done) ActionBar(vm, specs, enabled = !busy)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 90.dp)) { data ->
            Snackbar(data, containerColor = Palette.Ink, contentColor = Color.White, shape = RoundedCornerShape(18.dp))
        }
    }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            containerColor = Color.White,
            shape = RoundedCornerShape(30.dp),
            title = { Text("Apply ${vm.pendingCount} changes?", fontFamily = DisplayFont, color = Palette.Ink) },
            text = { Text("Some swipes haven't been applied to your gallery yet.", color = Palette.InkSoft) },
            confirmButton = {
                TextButton(onClick = { confirmExit = false; vm.startCommit(exit = true) }) {
                    Text("Apply and exit", color = Palette.PinkDeep, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmExit = false; vm.leaveSession() }) { Text("Discard", color = Palette.Rose) }
                    TextButton(onClick = { confirmExit = false }) { Text("Cancel", color = Palette.InkSoft) }
                }
            }
        )
    }
}

@Composable
private fun TopBar(vm: MainViewModel, done: Boolean, busy: Boolean, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassCircleButton(onClick = onBack, size = 44.dp) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Palette.Ink, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (done) "All done" else "${vm.index + 1} of ${vm.queue.size}",
                    fontFamily = DisplayFont, fontSize = 22.sp, color = Palette.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                val extra = if (vm.sessionMode == SwipeMode.CLEAN && vm.pendingBytes > 0) " · ${MediaRepo.formatSize(vm.pendingBytes)} to free" else ""
                Text(vm.sessionTitle + extra, fontSize = 12.sp, color = Palette.InkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (vm.current?.isVideo == true) {
                Spacer(Modifier.width(8.dp))
                GlassCircleButton(onClick = vm::toggleMute, size = 44.dp) {
                    Icon(
                        if (vm.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        "Mute", tint = Palette.Ink, modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (vm.pendingCount > 0) {
                Spacer(Modifier.width(8.dp))
                ApplyButton(count = vm.pendingCount, busy = busy) { vm.startCommit() }
            }
        }
        Spacer(Modifier.height(12.dp))
        val total = vm.queue.size.coerceAtLeast(1)
        val progress by animateFloatAsState((vm.index.toFloat() / total).coerceIn(0f, 1f), label = "progress")
        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.7f))) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().clip(RoundedCornerShape(50)).background(BrandGradientDeep))
        }
    }
}

/** Compact "apply" pill: icon + number (never wraps). */
@Composable
private fun ApplyButton(count: Int, busy: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.height(40.dp).clip(RoundedCornerShape(50))
            .background(if (busy) Brush.linearGradient(listOf(Palette.InkSoft, Palette.InkSoft)) else BrandGradientDeep)
            .clickable(enabled = !busy, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (busy) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
        else Icon(Icons.Default.DoneAll, "Apply", tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("$count", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun ActionBar(vm: MainViewModel, specs: Map<Dir, DirSpec?>, enabled: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SidePill(specs[Dir.LEFT], leftSide = true, enabled = enabled, modifier = Modifier.weight(1f)) { trigger.fire = Dir.LEFT }
        GlassCircleButton(onClick = vm::undo, enabled = enabled && vm.history.isNotEmpty(), size = 46.dp) {
            Icon(Icons.AutoMirrored.Filled.Undo, "Undo", tint = Palette.InkSoft, modifier = Modifier.size(20.dp))
        }
        specs[Dir.DOWN]?.let { s ->
            GlassCircleButton(onClick = { trigger.fire = Dir.DOWN }, enabled = enabled, size = 46.dp) {
                Icon(s.icon, s.label, tint = s.color, modifier = Modifier.size(20.dp))
            }
        }
        specs[Dir.UP]?.let { s ->
            GlassCircleButton(onClick = { trigger.fire = Dir.UP }, enabled = enabled, size = 46.dp) {
                Icon(s.icon, s.label, tint = s.color, modifier = Modifier.size(20.dp))
            }
        }
        SidePill(specs[Dir.RIGHT], leftSide = false, enabled = enabled, modifier = Modifier.weight(1f)) { trigger.fire = Dir.RIGHT }
    }
}

@Composable
private fun SidePill(spec: DirSpec?, leftSide: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val on = enabled && spec != null
    val color = spec?.color ?: Palette.InkSoft
    Row(
        modifier.height(52.dp).shadow(if (on) 10.dp else 0.dp, RoundedCornerShape(50), spotColor = color, ambientColor = color)
            .clip(RoundedCornerShape(50))
            .background(if (on) Brush.linearGradient(listOf(color, color.copy(alpha = 0.75f))) else Brush.linearGradient(listOf(Color(0xFFDCD8E6), Color(0xFFE6E1EE))))
            .clickable(enabled = on, onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (leftSide) Icons.AutoMirrored.Filled.ArrowBack else (spec?.icon ?: Icons.Default.Check),
            null, tint = Color.White, modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            spec?.label ?: "Not set", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
        )
        if (!leftSide) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Default.ChevronRight, null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun SwipeCard(
    item: MediaItem,
    muted: Boolean,
    specs: Map<Dir, DirSpec?>,
    badge: String?,
    enabled: Boolean,
    onSwiped: (Dir) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val offset = remember(item.id) { Animatable(Offset.Zero, Offset.VectorConverter) }
    val currentOnSwiped by rememberUpdatedState(onSwiped)
    val outer = RoundedCornerShape(34.dp)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val xThreshold = w * 0.28f
        val yThreshold = h * 0.20f

        fun classify(o: Offset): Dir? {
            val d = when {
                abs(o.y) > abs(o.x) && o.y < -yThreshold -> Dir.UP
                abs(o.y) > abs(o.x) && o.y > yThreshold -> Dir.DOWN
                o.x < -xThreshold -> Dir.LEFT
                o.x > xThreshold -> Dir.RIGHT
                else -> null
            }
            return d?.takeIf { specs[it] != null }
        }

        suspend fun flyAway(d: Dir) {
            val o = offset.value
            val dest = when (d) {
                Dir.LEFT -> Offset(-w * 1.6f, o.y)
                Dir.RIGHT -> Offset(w * 1.6f, o.y)
                Dir.UP -> Offset(o.x, -h * 1.6f)
                Dir.DOWN -> Offset(o.x, h * 1.6f)
            }
            offset.animateTo(dest, tween(220, easing = FastOutLinearInEasing))
            currentOnSwiped(d)
        }

        LaunchedEffect(trigger.fire, item.id) {
            val t = trigger.fire ?: return@LaunchedEffect
            trigger.fire = null
            if (enabled && specs[t] != null) flyAway(t)
        }

        val o = offset.value
        val horiz = abs(o.x) >= abs(o.y)
        val active: Dir? = when {
            horiz && o.x < 0 -> Dir.LEFT
            horiz && o.x > 0 -> Dir.RIGHT
            !horiz && o.y < 0 -> Dir.UP
            !horiz && o.y > 0 -> Dir.DOWN
            else -> null
        }
        val activeSpec = active?.let { specs[it] }
        val strength = when (active) {
            Dir.LEFT, Dir.RIGHT -> (abs(o.x) / xThreshold).coerceIn(0f, 1f)
            Dir.UP, Dir.DOWN -> (abs(o.y) / yThreshold).coerceIn(0f, 1f)
            null -> 0f
        }

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = o.x
                    translationY = o.y
                    rotationZ = (o.x / w) * 12f
                }
                .shadow(18.dp, outer, ambientColor = Palette.PinkDeep, spotColor = Palette.BlueDeep)
                .clip(outer)
                .background(Color.White)
                .padding(6.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Palette.MediaBg)
        ) {
            key(item.id) { MediaView(item, muted) }

            if (activeSpec != null && strength > 0f) {
                Box(Modifier.matchParentSize().background(activeSpec.color.copy(alpha = 0.28f * strength)))
            }

            if (badge != null) {
                Row(
                    Modifier.align(Alignment.TopStart).padding(12.dp).clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.92f)).padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Layers, null, tint = Palette.PinkDeep, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(badge, color = Palette.Ink, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }

            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))))
                    .padding(start = 18.dp, end = 18.dp, top = 28.dp, bottom = 16.dp)
            ) {
                Text(item.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Medium, fontSize = 15.sp)
                Text(
                    listOf(Grouping.fullDate(item.dateTaken), MediaRepo.formatSize(item.sizeBytes)).joinToString("  ·  "),
                    color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }

            if (activeSpec != null && strength > 0.05f) {
                val align = when (active) {
                    Dir.LEFT -> Alignment.TopEnd
                    Dir.RIGHT -> Alignment.TopStart
                    Dir.UP -> Alignment.BottomCenter
                    else -> Alignment.TopCenter
                }
                Row(
                    Modifier.align(align).padding(28.dp).alpha(strength).scale(0.8f + 0.2f * strength)
                        .shadow(8.dp, RoundedCornerShape(50))
                        .clip(RoundedCornerShape(50))
                        .background(Color.White)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(activeSpec.icon, null, tint = activeSpec.color, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(activeSpec.label, color = activeSpec.color, fontWeight = FontWeight.SemiBold, fontSize = 18.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = DisplayFont)
                }
            }
        }

        // Transparent gesture layer on top (so the video view can't steal the touches)
        Box(
            Modifier.fillMaxSize().pointerInput(item.id, enabled) {
                if (!enabled) return@pointerInput
                detectDragGestures(
                    onDragEnd = {
                        scope.launch {
                            val d = classify(offset.value)
                            if (d == null) offset.animateTo(Offset.Zero, spring(dampingRatio = 0.6f, stiffness = 400f))
                            else flyAway(d)
                        }
                    },
                    onDragCancel = { scope.launch { offset.animateTo(Offset.Zero) } },
                ) { change, drag ->
                    change.consume()
                    scope.launch { offset.snapTo(offset.value + drag) }
                }
            }
        )
    }
}

@Composable
private fun MediaView(item: MediaItem, muted: Boolean) {
    if (!item.isVideo) {
        AsyncImage(
            model = item.uri, contentDescription = item.name,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit
        )
        return
    }
    var player by remember(item.id) { mutableStateOf<MediaPlayer?>(null) }
    var failed by remember(item.id) { mutableStateOf(false) }
    val mutedNow by rememberUpdatedState(muted)

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                FrameLayout(ctx).apply {
                    val vv = VideoView(ctx)
                    addView(vv, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER
                    ))
                    vv.setOnPreparedListener { mp ->
                        mp.isLooping = true
                        val v = if (mutedNow) 0f else 1f
                        mp.setVolume(v, v)
                        player = mp
                        vv.start()
                    }
                    vv.setOnErrorListener { _, _, _ -> failed = true; true }
                    vv.setVideoURI(item.uri)
                }
            },
            onRelease = { frame ->
                (frame.getChildAt(0) as? VideoView)?.stopPlayback()
                player = null
            }
        )
        if (player == null) {
            // Thumbnail while the video loads (or if it can't play)
            AsyncImage(item.uri, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            Box(
                Modifier.align(Alignment.Center).size(64.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.PlayArrow, null, tint = if (failed) Palette.Rose else Palette.PinkDeep, modifier = Modifier.size(34.dp))
            }
        }
    }
    LaunchedEffect(muted, player) {
        player?.let { runCatching { val v = if (muted) 0f else 1f; it.setVolume(v, v) } }
    }
}

@Composable
private fun DoneView(vm: MainViewModel) {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(64.dp).clip(CircleShape).background(BrandGradientDeep), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(32.dp))
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    if (vm.sessionMode == SwipeMode.CLEAN) "All clean" else "Beautifully sorted",
                    fontFamily = DisplayFont, fontSize = 28.sp, color = Palette.Ink
                )
                if (vm.sessionMode == SwipeMode.CLEAN && vm.freedBytes > 0) {
                    Text("${MediaRepo.formatSize(vm.freedBytes)} freed", color = Palette.PinkDeep, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                }
                Spacer(Modifier.height(18.dp))
                if (vm.sessionMode == SwipeMode.CLEAN) {
                    StatRow(Icons.Default.DeleteOutline, "Moved to Trash", vm.doneDeleted, Palette.Rose)
                    StatRow(Icons.Default.Check, "Kept", vm.doneKept, Palette.BlueDeep)
                    StatRow(Icons.Default.Favorite, "Favourites", vm.doneFav, Palette.PinkDeep)
                } else {
                    vm.left?.let { StatRow(Icons.Default.Folder, it.name, vm.doneLeft, Palette.BlueDeep) }
                    vm.right?.let { StatRow(Icons.Default.Folder, it.name, vm.doneRight, Palette.PinkDeep) }
                    StatRow(Icons.Default.DeleteOutline, "Moved to Trash", vm.doneDeleted, Palette.Rose)
                }
                if (vm.pendingCount > 0) {
                    Spacer(Modifier.height(10.dp))
                    Text("${vm.pendingCount} change(s) not applied yet", color = Palette.InkSoft, fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                    GradientButton("Apply now", { vm.startCommit() }, Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(14.dp))
                GradientButton(
                    "Back", { vm.startCommit(exit = true) }, Modifier.fillMaxWidth(),
                    brush = Brush.linearGradient(listOf(Palette.Blue, Palette.Pink))
                )
            }
        }
    }
}

@Composable
private fun StatRow(icon: ImageVector, name: String, count: Int, color: Color) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = 0.10f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(name, Modifier.weight(1f), color = Palette.Ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(8.dp))
        Text("$count", color = color, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, maxLines = 1, softWrap = false)
    }
}

package com.swipesort.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/** Swipe tab: choose Clean (keep / delete), a Smart clean group, or Organize (two albums). */
@Composable
fun SetupScreen(vm: MainViewModel) {
    var picking by remember { mutableStateOf<String?>(null) } // "source", "left", "right", "clean"
    val all = Library.items
    val kept = vm.kept
    val includeKept = vm.includeKept
    val cleanable = remember(all, kept, includeKept) { vm.cleanable(all) }
    val smart = remember(cleanable) { SmartClean.build(cleanable) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(Modifier.padding(top = 12.dp, bottom = 4.dp)) {
                BrandTitle()
                Text(
                    if (vm.mode == SwipeMode.CLEAN) "Keep what matters, free up space." else "Send each item to the right album.",
                    color = Palette.InkSoft, fontSize = 15.sp, fontStyle = FontStyle.Italic, fontFamily = DisplayFont,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        item { ModeSwitch(vm.mode, vm::updateMode) }

        if (vm.loading) item {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Palette.PinkDeep)
            }
        }

        when (vm.mode) {
            SwipeMode.CLEAN -> cleanSection(vm, cleanable, smart, onPickAlbum = { picking = "clean" })
            SwipeMode.ORGANIZE -> organizeSection(vm, onPick = { picking = it })
        }

        if (Build.VERSION.SDK_INT >= 31 && !vm.canManageMedia) item { FastModeCard() }
        item { Spacer(Modifier.height(20.dp)) }
    }

    when (picking) {
        "source" -> AlbumPickerDialog(
            title = "Album to organize",
            albums = vm.albums,
            onPick = { vm.updateSource(it.bucketId); picking = null },
            onDismiss = { picking = null }
        )
        "clean" -> AlbumPickerDialog(
            title = "Album to clean",
            albums = vm.albums,
            onPick = { a -> picking = null; vm.startClean(all.filter { it.bucketId == a.bucketId }, a.name) },
            onDismiss = { picking = null }
        )
        "left", "right" -> TargetPickerDialog(
            title = if (picking == "left") "Swipe left sends to" else "Swipe right sends to",
            targets = vm.allTargets(),
            onPick = { t ->
                if (picking == "left") vm.updateLeft(t) else vm.updateRight(t)
                picking = null
            },
            onCreate = { name -> vm.createAlbum(name) },
            onDismiss = { picking = null }
        )
    }
}

@Composable
private fun ModeSwitch(mode: SwipeMode, onChange: (SwipeMode) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.85f))
            .border(1.dp, Color.White, RoundedCornerShape(50)).padding(4.dp)
    ) {
        listOf(
            Triple(SwipeMode.CLEAN, "Clean", Icons.Default.CleaningServices),
            Triple(SwipeMode.ORGANIZE, "Organize", Icons.Default.Folder),
        ).forEach { (m, label, icon) ->
            val selected = m == mode
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(50))
                    .background(if (selected) BrandGradientDeep else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)))
                    .clickable { onChange(m) }.padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, null, tint = if (selected) Color.White else Palette.InkSoft, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(label, color = if (selected) Color.White else Palette.Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
            }
        }
    }
}

/** What each swipe direction does, with icons. */
@Composable
fun GestureLegend(mode: SwipeMode, leftName: String?, rightName: String?) {
    val rows = if (mode == SwipeMode.CLEAN) listOf(
        Triple(Icons.AutoMirrored.Filled.ArrowBack, "Delete", Palette.Rose),
        Triple(Icons.AutoMirrored.Filled.ArrowForward, "Keep", Palette.BlueDeep),
        Triple(Icons.Default.ArrowUpward, "Favourite", Palette.PinkDeep),
        Triple(Icons.Default.ArrowDownward, "Decide later", Palette.InkSoft),
    ) else listOf(
        Triple(Icons.AutoMirrored.Filled.ArrowBack, leftName ?: "Left album", Palette.BlueDeep),
        Triple(Icons.AutoMirrored.Filled.ArrowForward, rightName ?: "Right album", Palette.PinkDeep),
        Triple(Icons.Default.ArrowUpward, "Delete", Palette.Rose),
        Triple(Icons.Default.ArrowDownward, "Skip", Palette.InkSoft),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (icon, label, color) ->
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.10f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(26.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                            Icon(icon, null, tint = color, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(label, color = Palette.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private fun smartIcon(g: SmartGroup): ImageVector = when (g) {
    SmartGroup.SIMILAR -> Icons.Default.BurstMode
    SmartGroup.SCREENSHOTS -> Icons.Default.Screenshot
    SmartGroup.BIG_VIDEOS -> Icons.Default.VideoFile
    SmartGroup.WHATSAPP -> Icons.Default.Forum
    SmartGroup.DOWNLOADS -> Icons.Default.Download
    SmartGroup.THIS_MONTH -> Icons.Default.History
}

private fun LazyListScope.cleanSection(
    vm: MainViewModel,
    cleanable: List<MediaItem>,
    smart: List<SmartSet>,
    onPickAlbum: () -> Unit,
) {
    item {
        GlassCard(Modifier.fillMaxWidth()) {
            SmallCapsLabel("How it works")
            Spacer(Modifier.height(10.dp))
            GestureLegend(SwipeMode.CLEAN, null, null)
            Spacer(Modifier.height(8.dp))
            Text("Deleted items go to the phone's Trash for 30 days. Kept items won't come back next time.",
                fontSize = 12.sp, color = Palette.InkSoft)
        }
    }
    item {
        StartRow(
            icon = Icons.Default.PhotoLibrary,
            title = "Whole gallery",
            subtitle = "${cleanable.size} items · ${MediaRepo.formatSize(cleanable.sumOf { it.sizeBytes })}",
            enabled = cleanable.isNotEmpty(),
            onClick = { vm.startClean(Library.items, "Whole gallery") }
        )
    }
    item {
        StartRow(
            icon = Icons.Default.Collections,
            title = "One album",
            subtitle = "Pick the album to clean",
            enabled = vm.albums.isNotEmpty(),
            onClick = onPickAlbum
        )
    }
    item { SmallCapsLabel("Smart clean", Modifier.padding(top = 6.dp, start = 2.dp)) }
    val pairs = smart.chunked(2)
    items(pairs.size) { i ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
            pairs[i].forEach { set ->
                SmartCleanCard(set, Modifier.weight(1f).fillMaxHeight()) {
                    vm.startClean(set.items, set.group.title, set.labels)
                }
            }
            if (pairs[i].size == 1) Spacer(Modifier.weight(1f))
        }
    }
    item {
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Show kept items again", color = Palette.Ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${vm.kept.size} kept so far", color = Palette.InkSoft, fontSize = 12.sp, maxLines = 1)
                }
                Switch(
                    checked = vm.includeKept, onCheckedChange = vm::updateIncludeKept,
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = Palette.Pink, checkedThumbColor = Color.White,
                        uncheckedTrackColor = Palette.BlueSoft, uncheckedThumbColor = Palette.Blue,
                        uncheckedBorderColor = Color.Transparent
                    )
                )
            }
            if (vm.kept.isNotEmpty()) {
                TextButton(onClick = vm::resetKept, contentPadding = PaddingValues(0.dp)) {
                    Icon(Icons.Default.RestartAlt, null, tint = Palette.PinkDeep, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Forget kept items", color = Palette.PinkDeep)
                }
            }
        }
    }
}

@Composable
private fun StartRow(icon: ImageVector, title: String, subtitle: String, enabled: Boolean, onClick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f), onClick = if (enabled) onClick else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Palette.BlueSoft, Palette.PinkSoft))),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Palette.PinkDeep)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontFamily = DisplayFont, fontSize = 20.sp, color = Palette.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, fontSize = 13.sp, color = Palette.InkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(40.dp).clip(CircleShape).background(BrandGradientDeep), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.PlayArrow, "Start", tint = Color.White)
            }
        }
    }
}

@Composable
private fun SmartCleanCard(set: SmartSet, modifier: Modifier, onClick: () -> Unit) {
    val enabled = set.items.isNotEmpty()
    GlassCard(modifier.alpha(if (enabled) 1f else 0.5f), onClick = if (enabled) onClick else null) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(BrandGradient), contentAlignment = Alignment.Center) {
            Icon(smartIcon(set.group), null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(set.group.title, color = Palette.Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (enabled) "${set.items.size} · ${MediaRepo.formatSize(set.bytes)}" else "Nothing to clean",
            color = Palette.PinkDeep, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(4.dp))
        Text(set.group.hint, color = Palette.InkSoft, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private fun LazyListScope.organizeSection(vm: MainViewModel, onPick: (String) -> Unit) {
    item {
        val sourceAlbum = vm.albums.firstOrNull { it.bucketId == vm.sourceBucket }
        GlassCard(Modifier.fillMaxWidth()) {
            SmallCapsLabel("Album to organize")
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { onPick("source") },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Thumb(sourceAlbum?.coverUri, Icons.Default.PhotoLibrary, Brush.linearGradient(listOf(Palette.BlueSoft, Palette.PinkSoft)), 60)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(sourceAlbum?.name ?: "Choose an album", fontFamily = DisplayFont, fontSize = 22.sp, color = Palette.Ink,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(sourceAlbum?.let { "${it.count} items · ${it.videoCount} videos" } ?: "Tap to pick",
                        fontSize = 13.sp, color = Palette.InkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MediaFilter.entries.forEach { f ->
                    PillToggle(
                        text = when (f) { MediaFilter.ALL -> "All"; MediaFilter.PHOTOS -> "Photos"; MediaFilter.VIDEOS -> "Videos" },
                        selected = vm.filter == f,
                        onClick = { vm.updateFilter(f) }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Newest first", Modifier.weight(1f), color = Palette.Ink, fontSize = 15.sp)
                Switch(
                    checked = vm.newestFirst, onCheckedChange = vm::updateNewestFirst,
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = Palette.Pink, checkedThumbColor = Color.White,
                        uncheckedTrackColor = Palette.BlueSoft, uncheckedThumbColor = Palette.Blue,
                        uncheckedBorderColor = Color.Transparent
                    )
                )
            }
        }
    }
    item {
        GlassCard(Modifier.fillMaxWidth()) {
            SmallCapsLabel("Your swipes")
            Spacer(Modifier.height(10.dp))
            DestinationRow(Icons.AutoMirrored.Filled.ArrowBack, "Swipe left", vm.left, Palette.BlueDeep, Palette.BlueSoft) { onPick("left") }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                HorizontalDivider(color = Palette.Lilac)
                GlassCircleButton(onClick = vm::swapSides, size = 36.dp) {
                    Icon(Icons.Default.SwapVert, "Swap left and right", tint = Palette.PinkDeep, modifier = Modifier.size(20.dp))
                }
            }
            DestinationRow(Icons.AutoMirrored.Filled.ArrowForward, "Swipe right", vm.right, Palette.PinkDeep, Palette.PinkSoft) { onPick("right") }
            Spacer(Modifier.height(12.dp))
            GestureLegend(SwipeMode.ORGANIZE, vm.left?.name, vm.right?.name)
        }
    }
    item {
        val count = vm.sourceItems().size
        GradientButton(
            text = if (count > 0) "Start organizing ($count)" else "Start organizing",
            onClick = vm::startSession,
            enabled = count > 0 && (vm.left != null || vm.right != null),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun FastModeCard() {
    val ctx = LocalContext.current
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(BrandGradient), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Text("Turn on fast mode", fontWeight = FontWeight.SemiBold, color = Palette.Ink, fontSize = 16.sp)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Allow \"Media management\" for SwipeSort and Android stops asking you to confirm every batch of deletes and moves.",
            fontSize = 13.sp, color = Palette.InkSoft
        )
        TextButton(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, Uri.parse("package:${ctx.packageName}")))
        }) { Text("Open settings", color = Palette.PinkDeep, fontWeight = FontWeight.SemiBold) }
    }
}

@OptIn(ExperimentalTextApi::class)
@Composable
fun BrandTitle() {
    Text(
        "SwipeSort",
        style = TextStyle(
            brush = BrandGradientDeep,
            fontFamily = DisplayFont,
            fontSize = 42.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = (-0.5).sp
        )
    )
}

@Composable
private fun Thumb(uri: Uri?, icon: ImageVector, bg: Brush, sizeDp: Int) {
    Box(
        Modifier.size(sizeDp.dp).clip(RoundedCornerShape(18.dp)).background(bg),
        contentAlignment = Alignment.Center
    ) {
        if (uri != null) AsyncImage(uri, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(icon, null, tint = Palette.PinkDeep)
    }
}

@Composable
private fun DestinationRow(
    arrowIcon: ImageVector,
    direction: String,
    target: Target?,
    tint: Color,
    soft: Color,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(soft), contentAlignment = Alignment.Center) {
            Icon(arrowIcon, null, tint = tint)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(direction.uppercase(), fontSize = 11.sp, letterSpacing = 1.5.sp, color = tint, fontWeight = FontWeight.SemiBold)
            Text(
                target?.name ?: "Choose an album",
                fontFamily = DisplayFont, fontSize = 20.sp,
                color = if (target != null) Palette.Ink else Palette.InkSoft,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Text("Change", fontSize = 13.sp, color = Palette.InkSoft)
    }
}

@Composable
private fun PillToggle(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.clip(shape)
            .background(if (selected) BrandGradientDeep else Brush.linearGradient(listOf(Color.White, Color.White)))
            .border(1.dp, if (selected) Color.Transparent else Palette.Lilac, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp)
    ) {
        Text(text, color = if (selected) Color.White else Palette.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun AlbumPickerDialog(
    title: String,
    albums: List<Album>,
    onPick: (Album) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        shape = RoundedCornerShape(30.dp),
        title = { Text(title, fontFamily = DisplayFont, color = Palette.Ink) },
        text = {
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                items(albums, key = { it.bucketId }) { a ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onPick(a) }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Thumb(a.coverUri, Icons.Default.PhotoLibrary, Brush.linearGradient(listOf(Palette.BlueSoft, Palette.PinkSoft)), 48)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(a.name, fontWeight = FontWeight.SemiBold, color = Palette.Ink)
                            Text("${a.count} items · ${a.videoCount} videos", fontSize = 12.sp, color = Palette.InkSoft)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = Palette.PinkDeep) } }
    )
}

@Composable
fun TargetPickerDialog(
    title: String,
    targets: List<Target>,
    onPick: (Target?) -> Unit,
    onCreate: (String) -> Target?,
    onDismiss: () -> Unit,
) {
    var creating by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    if (creating) {
        AlertDialog(
            onDismissRequest = { creating = false },
            containerColor = Color.White,
            shape = RoundedCornerShape(30.dp),
            title = { Text("New album", fontFamily = DisplayFont, color = Palette.Ink) },
            text = {
                Column {
                    OutlinedTextField(
                        value = newName, onValueChange = { newName = it },
                        singleLine = true, label = { Text("Album name") },
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Palette.Pink, focusedLabelColor = Palette.PinkDeep,
                            cursorColor = Palette.PinkDeep, unfocusedBorderColor = Palette.Lilac
                        )
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Created in Pictures/ when the first item is moved there.", fontSize = 12.sp, color = Palette.InkSoft)
                }
            },
            confirmButton = {
                TextButton(onClick = { onCreate(newName)?.let { onPick(it) } }, enabled = newName.isNotBlank()) {
                    Text("Create", color = Palette.PinkDeep, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = { TextButton(onClick = { creating = false }) { Text("Cancel", color = Palette.InkSoft) } }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        shape = RoundedCornerShape(30.dp),
        title = { Text(title, fontFamily = DisplayFont, color = Palette.Ink) },
        text = {
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                item {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(Brush.linearGradient(listOf(Palette.BlueSoft, Palette.PinkSoft)))
                            .clickable { creating = true }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Add, null, tint = Palette.PinkDeep)
                        Spacer(Modifier.width(12.dp))
                        Text("Create new album", color = Palette.Ink, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                items(targets, key = { it.relativePath }) { t ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onPick(t) }.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Folder, null, tint = Palette.Blue)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(t.name, fontWeight = FontWeight.SemiBold, color = Palette.Ink)
                            Text(t.relativePath, fontSize = 12.sp, color = Palette.InkSoft)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = Palette.PinkDeep) } },
        dismissButton = { TextButton(onClick = { onPick(null) }) { Text("Clear", color = Palette.InkSoft) } }
    )
}

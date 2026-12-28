@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.instackup.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.ui.PlayerView
import com.instackup.app.Screen
import com.instackup.app.data.Kind
import com.instackup.app.data.PostRow
import com.instackup.app.data.kindOf
import java.io.File

@Composable
fun HomeTab() {
    val vm = LocalVm.current
    val repo = LocalRepo.current
    val posts by load { posts("post", "archived", "instant") }
    val stories by load { posts("story") }
    Column(Modifier.fillMaxSize()) {
        TopAppBar({ Wordmark() }, actions = {
            IconButton({ vm.chooseSkin(if (vm.skin == com.instackup.app.Skin.INSTAGRAM) com.instackup.app.Skin.EXPRESSIVE else com.instackup.app.Skin.INSTAGRAM) }) {
                Icon(Icons.Outlined.Palette, "Changer de thème")
            }
            IconButton({ vm.open(Screen.Settings) }) { Icon(Icons.Outlined.Settings, "Réglages") }
        }, colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
        val p = posts
        val st = stories
        // On attend les deux listes : un bandeau ajouté après coup resterait caché au-dessus du fil.
        if (p == null || st == null) Loader() else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "stories") { if (st.isNotEmpty()) StoryTray(st) }
            items(p, key = { it.id }, contentType = { "post" }) { PostCard(it) }
            item(key = "end") {
                Text("C'est tout ! ${Fmt.num(p.size)} publications de ${repo.username}", Modifier.fillMaxWidth().padding(24.dp),
                    MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Les stories de la sauvegarde, regroupées par mois. */
@Composable
private fun StoryTray(stories: List<PostRow>) {
    val vm = LocalVm.current
    val repo = LocalRepo.current
    val months = remember(stories) { stories.groupBy { Fmt.monthKey(it.ts) }.values.toList() }
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(months, key = { it[0].id }) { m ->
            val ids = remember(m) { m.sortedBy { it.ts }.map { it.id } }
            val cover = m[0].media[0]
            val open = { vm.open(Screen.Stories(ids, 0, listOf("story"))) }
            if (LocalIg.current) Column(Modifier.width(78.dp).clickable(null, null, onClick = open), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(78.dp).border(2.5.dp, StoryRing, CircleShape).padding(5.5.dp)) { LocalImage(repo.file(cover), Modifier.fillMaxSize().clip(CircleShape)) }
                Text(Fmt.monthShort(m[0].ts), Modifier.padding(top = 4.dp), fontSize = 12.sp, maxLines = 1)
            } else Box(Modifier.size(104.dp, 148.dp).clip(RoundedCornerShape(28.dp)).clickable(onClick = open)) {
                LocalImage(repo.file(cover), Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(.7f))))
                Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                    Text(Fmt.monthShort(m[0].ts), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(if (m.size > 1) "${m.size} stories" else "1 story", color = Color.White.copy(.85f), fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
fun PostCard(p: PostRow) {
    val vm = LocalVm.current
    val repo = LocalRepo.current
    val ig = LocalIg.current
    val c = MaterialTheme.colorScheme
    val pager = rememberPagerState { p.media.size }
    var open by rememberSaveable { mutableStateOf(false) }
    val ratio = remember(p) { p.media.maxOfOrNull { 1f / (repo.dim(it)?.ratio ?: 1f) }?.let { 1f / it }?.coerceIn(0.75f, 1.91f) ?: 1f }

    Column(if (ig) Modifier.padding(bottom = 14.dp) else Modifier.padding(horizontal = 12.dp, vertical = 8.dp).clip(RoundedCornerShape(32.dp)).background(c.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = if (ig) 12.dp else 16.dp, vertical = if (ig) 8.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(repo.username, if (ig) 34.dp else 44.dp, repo.photo)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(repo.username, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                if (p.place.isNotEmpty()) Text(p.place, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val badge = when (p.type) { "archived" -> "Archivée"; "instant" -> "Instant"; else -> null }
            if (badge != null) Text(badge, Modifier.clip(CircleShape).background(c.surfaceContainerHighest).padding(horizontal = 10.dp, vertical = 4.dp), c.onSurfaceVariant, fontSize = 11.sp)
        }
        Box(if (ig) Modifier else Modifier.padding(horizontal = 8.dp).clip(RoundedCornerShape(26.dp))) {
            HorizontalPager(pager, Modifier.fillMaxWidth().aspectRatio(ratio), beyondViewportPageCount = 1) { i ->
                Box(Modifier.fillMaxSize().clickable(null, null) { vm.open(Screen.Viewer(p.media, i)) }) {
                    LocalImage(repo.file(p.media[i]), Modifier.fillMaxSize())
                    if (kindOf(p.media[i]) == Kind.VIDEO) PlayBadge(Modifier.align(Alignment.Center))
                }
            }
            if (p.media.size > 1) Text("${pager.currentPage + 1}/${p.media.size}", Modifier.align(Alignment.TopEnd).padding(12.dp).clip(CircleShape)
                .background(Color.Black.copy(.6f)).padding(horizontal = 10.dp, vertical = 4.dp), Color.White, fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = if (ig) 12.dp else 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.FavoriteBorder, null, Modifier.size(26.dp))
            if (p.likes >= 0) Text(Fmt.num(p.likes), Modifier.padding(start = 6.dp), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Spacer(Modifier.width(14.dp))
            val ctx = LocalContext.current
            Icon(Icons.AutoMirrored.Outlined.Send, "Partager", Modifier.size(25.dp).clickable(null, null) { shareFile(ctx, repo.file(p.media[pager.currentPage])) })
            Spacer(Modifier.weight(1f))
            if (p.media.size in 2..12) Row(Modifier.padding(end = 4.dp), Arrangement.spacedBy(4.dp)) {
                repeat(p.media.size) { Box(Modifier.size(6.dp).clip(CircleShape).background(if (it == pager.currentPage) c.primary else c.outline)) }
            }
        }
        Column(Modifier.padding(horizontal = if (ig) 12.dp else 18.dp).padding(bottom = if (ig) 0.dp else 18.dp)) {
            if (p.caption.isNotEmpty()) Text(buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(repo.username) }; append(' '); append(p.caption)
            }, Modifier.clickable(null, null) { open = !open }, maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            if (p.tags.isNotEmpty()) Text("Avec ${p.tags}", Modifier.padding(top = 4.dp), c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            if (p.stats.isNotEmpty() && open) Text(p.stats.joinToString(" · ") { "${it.first} ${it.second}" }, Modifier.padding(top = 4.dp), c.onSurfaceVariant, fontSize = 12.sp)
            Text(Fmt.day(p.ts), Modifier.padding(top = 4.dp), c.onSurfaceVariant, fontSize = 12.sp)
        }
    }
}

@Composable
fun PlayBadge(modifier: Modifier = Modifier) = Box(modifier.size(58.dp).clip(CircleShape).background(Color.Black.copy(.45f)), Alignment.Center) {
    Icon(Icons.Rounded.PlayArrow, "Lire", Modifier.size(38.dp), Color.White)
}

@Composable
fun FeedScreen(s: Screen.Feed) {
    val posts by load(s) { posts(*s.types.toTypedArray()) }
    Column(Modifier.fillMaxSize()) {
        BackBar(s.title)
        val p = posts
        if (p == null) Loader()
        else LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(p.indexOfFirst { it.id == s.startId }.coerceAtLeast(0)), PaddingValues(bottom = 48.dp)) {
            items(p, key = { it.id }) { PostCard(it) }
        }
    }
}

@Composable
fun VideoPlayer(file: File, playing: Boolean, controls: Boolean, modifier: Modifier = Modifier, onProgress: (Float) -> Unit = {}, onEnd: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    // Certains décodeurs matériels refusent de vieux encodages : second essai en logiciel, puis message d'erreur.
    var software by remember(file) { mutableStateOf(false) }
    var failed by remember(file) { mutableStateOf(false) }
    if (failed) {
        Box(modifier, Alignment.Center) {
            LocalImage(file, Modifier.fillMaxSize(), ContentScale.Fit)
            Text("Vidéo illisible sur cet appareil", Modifier.clip(CircleShape).background(Color.Black.copy(.6f)).padding(horizontal = 14.dp, vertical = 8.dp), Color.White)
        }
        if (onEnd != null && playing) LaunchedEffect(file) { kotlinx.coroutines.delay(4000); onEnd() }
        return
    }
    val player = remember(file, software) {
        val renderers = DefaultRenderersFactory(ctx).setEnableDecoderFallback(true)
        if (software) renderers.setMediaCodecSelector { mime, secure, tunnel ->
            MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunnel).sortedBy { !it.softwareOnly }
        }
        ExoPlayer.Builder(ctx, renderers).build().apply {
            setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(file)))
            repeatMode = if (onEnd == null) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            prepare()
        }
    }
    val end by rememberUpdatedState(onEnd)
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) end?.invoke() }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { if (software) failed = true else software = true }
        }
        player.addListener(l)
        onDispose { player.release() }
    }
    // Pas de son en arrière-plan.
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(player, owner) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) player.pause() }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    LaunchedEffect(player, playing) {
        player.playWhenReady = playing
        while (playing) { if (player.duration > 0) onProgress(player.currentPosition.toFloat() / player.duration); kotlinx.coroutines.delay(50) }
    }
    AndroidView({ PlayerView(it).apply { useController = controls; setShowNextButton(false); setShowPreviousButton(false); controllerAutoShow = false } },
        modifier, update = { it.player = player })
}

@Composable
fun StoriesScreen(s: Screen.Stories) {
    val vm = LocalVm.current
    val repo = LocalRepo.current
    val all by load(s) { posts(*s.types.toTypedArray()).associateBy { it.id }.let { m -> s.ids.mapNotNull(m::get) } }
    var at by rememberSaveable { mutableIntStateOf(s.start) }
    var held by remember { mutableStateOf(false) }
    val list = all
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (list.isNullOrEmpty()) return@Box
        val p = list[at.coerceIn(list.indices)]
        val progress = remember(at) { Animatable(0f) }
        var videoProgress by remember(at) { mutableFloatStateOf(0f) }
        val video = kindOf(p.media[0]) == Kind.VIDEO
        fun next() { if (at < list.lastIndex) at++ else vm.back() }
        if (!video) LaunchedEffect(at, held) {
            if (!held) { progress.animateTo(1f, tween(((1 - progress.value) * 5000).toInt(), easing = LinearEasing)); next() }
        }
        val file = repo.file(p.media[0])
        Box(Modifier.fillMaxSize().systemBarsPadding().padding(bottom = 64.dp).clip(RoundedCornerShape(12.dp))) {
            if (video) key(at) { VideoPlayer(file, !held, false, Modifier.fillMaxSize(), { videoProgress = it }, ::next) }
            else LocalImage(file, Modifier.fillMaxSize(), ContentScale.Fit)
            Box(Modifier.fillMaxSize().pointerInput(at) {
                detectTapGestures(onPress = { held = true; tryAwaitRelease(); held = false }, onLongPress = {}, onTap = { o ->
                    if (o.x < size.width / 3f) { if (at > 0) at-- } else next()
                })
            })
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(.45f), Color.Transparent))).padding(10.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(if (list.size > 30) 1.dp else 3.dp)) {
                    list.indices.forEach { i ->
                        val f = when { i < at -> 1f; i > at -> 0f; video -> videoProgress; else -> progress.value }
                        Box(Modifier.weight(1f).height(if (LocalIg.current) 2.dp else 4.dp).clip(CircleShape).background(Color.White.copy(.35f))) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(f.coerceIn(0f, 1f)).background(Color.White))
                        }
                    }
                }
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(repo.username, 34.dp, repo.photo)
                    Text(repo.username, Modifier.padding(start = 10.dp), Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(Fmt.full(p.ts), Modifier.weight(1f).padding(start = 8.dp), Color.White.copy(.75f), fontSize = 13.sp)
                    IconButton(vm::back) { Icon(Icons.Outlined.Close, "Fermer", tint = Color.White) }
                }
            }
            if (p.caption.isNotBlank()) Text(p.caption, Modifier.align(Alignment.BottomCenter).padding(16.dp).clip(RoundedCornerShape(12.dp))
                .background(Color.Black.copy(.5f)).padding(horizontal = 12.dp, vertical = 8.dp), Color.White, fontSize = 14.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        val ctx = LocalContext.current
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().height(64.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
                // Statistiques réelles fournies par l'export, quand elles existent.
                p.stats.filter { it.second != "0" }.forEach { (k, v) ->
                    Column { Text(v, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp); Text(k, color = Color.White.copy(.7f), fontSize = 11.sp) }
                }
            }
            IconButton({ shareFile(ctx, file) }) { Icon(Icons.AutoMirrored.Outlined.Send, "Partager", tint = Color.White) }
        }
    }
}

@Composable
fun ViewerScreen(s: Screen.Viewer) {
    val vm = LocalVm.current
    val repo = LocalRepo.current
    val ctx = LocalContext.current
    val pager = rememberPagerState(s.index) { s.media.size }
    var zoomed by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed) { i ->
            val f = repo.file(s.media[i])
            when (kindOf(f.path)) {
                Kind.IMAGE -> Zoomable({ if (i == pager.currentPage) zoomed = it }) { LocalImage(f, Modifier.fillMaxSize(), ContentScale.Fit) }
                // Un seul lecteur vidéo actif à la fois.
                else -> if (i == pager.settledPage) VideoPlayer(f, true, true, Modifier.fillMaxSize().systemBarsPadding().padding(top = 56.dp))
                else LocalImage(f, Modifier.fillMaxSize(), ContentScale.Fit)
            }
        }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(vm::back) { Icon(Icons.Outlined.Close, "Fermer", tint = Color.White) }
            Text(if (s.media.size > 1) "${pager.currentPage + 1} / ${s.media.size}" else "", Modifier.weight(1f), Color.White)
            IconButton({ shareFile(ctx, repo.file(s.media[pager.currentPage])) }) { Icon(Icons.AutoMirrored.Outlined.Send, "Partager", tint = Color.White) }
        }
    }
}

@Composable
private fun Zoomable(onZoom: (Boolean) -> Unit, content: @Composable () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    fun set(s: Float, p: Offset, w: Int, h: Int) {
        scale = s.coerceIn(1f, 6f)
        val mx = w * (scale - 1) / 2; val my = h * (scale - 1) / 2
        pan = Offset(p.x.coerceIn(-mx, mx), p.y.coerceIn(-my, my))
        onZoom(scale > 1.01f)
    }
    Box(Modifier.fillMaxSize()
        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { set(if (scale > 1f) 1f else 2.5f, Offset.Zero, size.width, size.height) }) }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(false)
                do {
                    val e = awaitPointerEvent()
                    if (e.changes.count { it.pressed } > 1 || scale > 1.01f) {
                        set(scale * e.calculateZoom(), pan + e.calculatePan(), size.width, size.height)
                        e.changes.forEach { it.consume() }
                    }
                } while (e.changes.any { it.pressed })
            }
        }
        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = pan.x; translationY = pan.y }) { content() }
}

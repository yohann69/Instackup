@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.instackup.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil3.compose.AsyncImagePainter
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.request.ImageRequest
import coil3.video.videoFrameMillis
import com.instackup.app.data.Kind
import com.instackup.app.data.Query
import com.instackup.app.data.Repo
import com.instackup.app.data.kindOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Normalizer
import kotlin.math.absoluteValue

val LocalRepo = staticCompositionLocalOf<Repo> { error("repo") }

/** Charge une valeur hors du thread principal. */
@Composable
fun <T> load(vararg keys: Any?, block: Repo.() -> T): State<T?> {
    val repo = LocalRepo.current
    return produceState<T?>(null, repo, *keys) { value = withContext(Dispatchers.IO) { repo.block() } }
}

@Composable
fun Loader(modifier: Modifier = Modifier) = Box(modifier.fillMaxSize(), Alignment.Center) {
    if (LocalIg.current) CircularProgressIndicator(Modifier.size(28.dp), MaterialTheme.colorScheme.onSurfaceVariant, 2.dp)
    else LoadingIndicator(Modifier.size(64.dp))
}

@Composable
fun Empty(title: String, sub: String = "", icon: ImageVector? = null, modifier: Modifier = Modifier) =
    Column(modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        if (icon != null) Icon(icon, null, Modifier.size(56.dp).padding(bottom = 12.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (sub.isNotEmpty()) Text(sub, Modifier.padding(top = 6.dp), MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium)
    }

private val avatarColors = listOf(0xFFF58529 to 0xFFDD2A7B, 0xFF8134AF to 0xFF515BD4, 0xFF00B09B to 0xFF2D8CFF, 0xFFFF5F6D to 0xFFFFB347,
    0xFF4776E6 to 0xFF8E54E9, 0xFF11998E to 0xFF56AB2F, 0xFFDA4453 to 0xFF89216B, 0xFF3A7BD5 to 0xFF00B4DB)

private val shapes @Composable get() = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Sunny, MaterialShapes.Cookie6Sided,
    MaterialShapes.Pentagon, MaterialShapes.Cookie4Sided, MaterialShapes.Ghostish, MaterialShapes.Clover8Leaf, MaterialShapes.Gem)

/** L'export ne contient pas les photos des autres comptes : on dessine leurs initiales. */
@Composable
fun Avatar(name: String, size: Dp, file: File? = null, modifier: Modifier = Modifier) {
    val h = name.hashCode().absoluteValue
    val shape: Shape = if (LocalIg.current) CircleShape else shapes[h % 9].toShape()
    val m = modifier.size(size).clip(shape)
    if (file != null && file.exists()) { LocalImage(file, m); return }
    val scheme = MaterialTheme.colorScheme
    val (bg, fg) = if (LocalIg.current) avatarColors[h % 8].let { Brush.linearGradient(listOf(Color(it.first), Color(it.second))) } to Color.White
    else when (h / 9 % 3) {
        0 -> SolidColor(scheme.primaryContainer) to scheme.onPrimaryContainer
        1 -> SolidColor(scheme.secondaryContainer) to scheme.onSecondaryContainer
        else -> SolidColor(scheme.tertiaryContainer) to scheme.onTertiaryContainer
    }
    Box(m.background(bg), Alignment.Center) {
        val initial = remember(name) {
            val cp = name.codePoints().filter { Character.isLetterOrDigit(it) }.findFirst()
            if (cp.isPresent) String(Character.toChars(cp.asInt)).uppercase() else name.firstOrNull { !it.isSurrogate() }?.toString() ?: "?"
        }
        Text(initial, color = fg, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.42f).sp, lineHeight = (size.value * 0.5f).sp)
    }
}

/** Image ou première image d'une vidéo, avec un repli discret si le fichier manque. */
@Composable
fun LocalImage(file: File, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop, badge: Boolean = false) {
    val video = kindOf(file.path) == Kind.VIDEO
    val ctx = LocalContext.current
    val req = remember(file) { ImageRequest.Builder(ctx).data(file).apply { if (video) videoFrameMillis(100) }.build() }
    Box(modifier) {
        SubcomposeAsyncImage(req, null, Modifier.fillMaxSize(), contentScale = scale) {
            val s by painter.state.collectAsState()
            when (s) {
                is AsyncImagePainter.State.Error -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
                    Icon(Icons.Outlined.HideImage, "Média illisible", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is AsyncImagePainter.State.Success -> SubcomposeAsyncImageContent()
                else -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
            }
        }
        if (video && badge) Icon(Icons.Rounded.PlayArrow, "Vidéo", Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp), Color.White)
    }
}

@Composable
fun BackBar(title: String, sub: String = "", actions: @Composable RowScope.() -> Unit = {}) {
    val vm = LocalVm.current
    TopBar(title, sub, { IconButton(vm::back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") } }, actions)
}

@Composable
fun TopBar(title: String, sub: String = "", nav: @Composable () -> Unit = {}, actions: @Composable RowScope.() -> Unit = {}) {
    val ig = LocalIg.current
    TopAppBar(
        title = {
            Column {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = if (ig) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMediumEmphasized.copy(fontSize = if (sub.isEmpty()) 26.sp else 22.sp))
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        },
        navigationIcon = nav, actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    val ig = LocalIg.current
    val focus = LocalFocusManager.current
    val c = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(if (ig) RoundedCornerShape(10.dp) else CircleShape)
        .background(if (ig) c.surfaceContainerHigh else c.surfaceContainerHighest).heightIn(min = if (ig) 38.dp else 54.dp).padding(horizontal = if (ig) 12.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Search, null, Modifier.size(20.dp), c.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            BasicTextField(value, onChange, Modifier.fillMaxWidth(), singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface),
                cursorBrush = SolidColor(c.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
        }
        if (value.isNotEmpty()) IconButton({ onChange("") }, Modifier.size(32.dp)) { Icon(Icons.Outlined.Close, "Effacer", Modifier.size(18.dp), c.onSurfaceVariant) }
    }
}

@Composable
fun Chips(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val ig = LocalIg.current
    LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(if (ig) 8.dp else 4.dp)) {
        itemsIndexed(options) { i, o ->
            if (ig) {
                val on = i == selected
                Text(o, Modifier.clip(RoundedCornerShape(9.dp)).background(if (on) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { onSelect(i) }.padding(horizontal = 14.dp, vertical = 8.dp), if (on) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            } else ToggleButton(i == selected, { onSelect(i) }) { Text(o) }
        }
    }
}

/** Ligne plate côté Instagram, carte segmentée côté Material 3 Expressive. */
@Composable
fun Cell(index: Int, count: Int, onClick: (() -> Unit)?, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val click = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    if (LocalIg.current) Row(modifier.fillMaxWidth().then(click).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    else {
        val top = if (index == 0) 24.dp else 6.dp
        val bottom = if (index == count - 1) 24.dp else 6.dp
        Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 1.dp).clip(RoundedCornerShape(top, top, bottom, bottom))
            .background(MaterialTheme.colorScheme.surfaceContainer).then(click).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
fun Label(text: String) = Text(text, Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp), fontWeight = FontWeight.Bold,
    color = if (LocalIg.current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
    style = if (LocalIg.current) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleMediumEmphasized)

/** Surligne chaque mot cherché, sans tenir compte des accents ni de la casse. */
fun highlight(text: String, query: Query, color: Color, window: Boolean = false): AnnotatedString {
    val needles = if (query.useLike) listOf(query.raw.lowercase()) else query.tokens
    val folded = StringBuilder(); val map = ArrayList<Int>(text.length)
    text.forEachIndexed { i, c ->
        val f = if (c.code < 128) c.lowercaseChar().toString() else if (c.isSurrogate()) c.toString()
        else Normalizer.normalize(c.toString(), Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }.lowercase()
        f.forEach { folded.append(it); map.add(i) }
    }
    val hits = ArrayList<IntRange>()
    for (n in needles) {
        if (n.isEmpty()) continue
        var at = folded.indexOf(n)
        while (at >= 0) {
            if (query.useLike || at == 0 || !folded[at - 1].isLetterOrDigit()) hits.add(map[at]..map[at + n.length - 1])
            at = folded.indexOf(n, at + n.length)
        }
    }
    var from = 0
    if (window) hits.minOfOrNull { it.first }?.let { if (it > 60) { from = it - 40; if (text[from].isLowSurrogate()) from-- } }
    return buildAnnotatedString {
        if (from > 0) append("…")
        val shift = length - from
        append(text.substring(from).let { if (window) it.replace('\n', ' ') else it })
        for (h in hits) if (h.first >= from) addStyle(SpanStyle(fontWeight = FontWeight.Bold, background = color), h.first + shift, h.last + 1 + shift)
    }
}

private val URL = Regex("""https?://[^\s<>"]+""")

fun linkify(text: String, color: Color): AnnotatedString = buildAnnotatedString {
    append(text)
    for (m in URL.findAll(text)) addLink(LinkAnnotation.Url(m.value, TextLinkStyles(SpanStyle(color = color, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline))), m.range.first, m.range.last + 1)
}

/** L'app n'a pas accès à Internet : les liens s'ouvrent dans Instagram ou le navigateur. */
fun openUrl(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { Toast.makeText(ctx, "Aucune application pour ouvrir ce lien", Toast.LENGTH_SHORT).show() }
}

fun shareFile(ctx: Context, f: File) {
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    val type = when (kindOf(f.path)) { Kind.VIDEO -> "video/*"; Kind.AUDIO -> "audio/*"; Kind.IMAGE -> "image/*" }
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
}

fun Modifier.hairlineTop(color: Color) = drawBehind { drawLine(color, androidx.compose.ui.geometry.Offset.Zero, androidx.compose.ui.geometry.Offset(size.width, 0f), 1f) }

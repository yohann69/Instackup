@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.instackup.app.ui

import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.instackup.app.AppVm
import com.instackup.app.R
import com.instackup.app.Screen
import com.instackup.app.Skin

@Composable
fun AppRoot(vm: AppVm) = InstackupTheme(vm) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        val repo = vm.repo
        when {
            vm.loading -> Loader()
            vm.progress != null -> ImportScreen(vm)
            repo == null -> Welcome(vm)
            else -> CompositionLocalProvider(LocalRepo provides repo) { Navigator(vm) }
        }
        vm.error?.let { msg ->
            AlertDialog({ vm.error = null }, { TextButton({ vm.error = null }) { Text("OK") } }, title = { Text("Import impossible") }, text = { Text(msg) })
        }
        if (vm.justImported) AlertDialog({ vm.justImported = false }, { TextButton({ vm.justImported = false }) { Text("Compris") } },
            title = { Text("Import terminé") },
            text = { Text("Messages, photos, vidéos et audios sont maintenant enregistrés dans l'application. Tu peux supprimer le fichier .zip de ton téléphone.\n\nAttention : désinstaller Instackup efface aussi ces données. Garde une copie du .zip ailleurs si tu y tiens.") })
    }
}

@Composable
private fun Navigator(vm: AppVm) {
    val holder = rememberSaveableStateHolder()
    val top = vm.stack.last()
    var depth by remember { mutableIntStateOf(vm.stack.size) }
    val forward = vm.stack.size >= depth
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(top.id) {
        depth = vm.stack.size
        keyboard?.hide()
    }
    BackHandler(vm.stack.size > 1 || vm.tab != 0) { if (vm.stack.size > 1) vm.back() else vm.tab = 0 }
    AnimatedContent(top, Modifier.fillMaxSize(), {
        val overlay = targetState.screen is Screen.Viewer || targetState.screen is Screen.Stories || initialState.screen is Screen.Viewer || initialState.screen is Screen.Stories
        if (overlay) fadeIn(tween(180)) togetherWith fadeOut(tween(180))
        else if (forward) (slideInHorizontally { it } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut())
        else (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { it } + fadeOut())
    }, contentKey = { it.id }, label = "nav") { e ->
        holder.SaveableStateProvider(e.id) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                when (val s = e.screen) {
                    Screen.Tabs -> Tabs(vm)
                    is Screen.Chat -> ChatScreen(s)
                    is Screen.ChatInfo -> ChatInfoScreen(s.thread)
                    is Screen.ChatSearch -> ChatSearchScreen(s.thread)
                    is Screen.Feed -> FeedScreen(s)
                    is Screen.Stories -> StoriesScreen(s)
                    is Screen.Viewer -> ViewerScreen(s)
                    is Screen.Items -> ItemsScreen(s)
                    is Screen.People -> PeopleScreen(s.start)
                    is Screen.Account -> AccountScreen(s)
                    Screen.AllData -> AllDataScreen()
                    Screen.Settings -> SettingsScreen()
                }
            }
        }
        // Oublie l'état des écrans définitivement fermés.
        DisposableEffect(e.id) { onDispose { if (vm.stack.none { it.id == e.id }) holder.removeState(e.id) } }
    }
}

private class Tab(val label: String, val on: ImageVector, val off: ImageVector)

private val tabs = listOf(
    Tab("Accueil", Icons.Filled.Home, Icons.Outlined.Home), Tab("Recherche", Icons.Filled.Search, Icons.Outlined.Search),
    Tab("Messages", Icons.AutoMirrored.Filled.Send, Icons.AutoMirrored.Outlined.Send),
    Tab("Activité", Icons.Filled.Favorite, Icons.Outlined.FavoriteBorder), Tab("Profil", Icons.Filled.Person, Icons.Outlined.Person),
)

@Composable
private fun Tabs(vm: AppVm) {
    val holder = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            holder.SaveableStateProvider(vm.tab) {
                when (vm.tab) { 0 -> HomeTab(); 1 -> SearchTab(); 2 -> InboxTab(); 3 -> ActivityTab(); else -> ProfileTab() }
            }
        }
        val repo = LocalRepo.current
        // Clavier ouvert : la barre d'onglets laisserait un vide au-dessus de lui.
        if (WindowInsets.isImeVisible) return@Column
        if (LocalIg.current) Row(Modifier.fillMaxWidth().hairlineTop(MaterialTheme.colorScheme.outlineVariant).navigationBarsPadding().height(50.dp)) {
            tabs.forEachIndexed { i, t ->
                Box(Modifier.weight(1f).fillMaxHeight().clickable(null, null, onClickLabel = t.label, role = Role.Tab) { vm.tab = i }.semantics { contentDescription = t.label; selected = vm.tab == i }, Alignment.Center) {
                    if (i == 4 && repo.photo != null) Avatar(repo.username, 27.dp, repo.photo,
                        if (vm.tab == 4) Modifier.border(2.dp, MaterialTheme.colorScheme.onBackground, CircleShape).padding(2.dp) else Modifier)
                    else Icon(if (vm.tab == i) t.on else t.off, null, Modifier.size(28.dp))
                }
            }
        } else ShortNavigationBar {
            tabs.forEachIndexed { i, t ->
                ShortNavigationBarItem(vm.tab == i, { vm.tab = i }, { Icon(if (vm.tab == i) t.on else t.off, null) }, { Text(t.label, maxLines = 1, fontSize = 11.sp) })
            }
        }
    }
}

@Composable
fun Wordmark(modifier: Modifier = Modifier, big: Boolean = false) = Text(
    "Instackup", modifier, fontFamily = if (LocalIg.current) FontFamily.Cursive else null, fontWeight = FontWeight.Bold,
    fontSize = if (big) (if (LocalIg.current) 48.sp else 42.sp) else if (LocalIg.current) 30.sp else 26.sp,
)

@Composable
fun rememberZipPicker(vm: AppVm): () -> Unit {
    val l = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> -> vm.import(uris) }
    return { l.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
}

@Composable
private fun Welcome(vm: AppVm) {
    val pick = rememberZipPicker(vm)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(28.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Box(Modifier.size(104.dp).clip(if (LocalIg.current) RoundedCornerShape(26.dp) else MaterialShapes.Cookie9Sided.toShape())
            .background(Brush.linearGradient(listOf(Color(0xFF5B2BE0), Color(0xFFE0357A), Color(0xFFFF7A3D)))), Alignment.Center) {
            Image(painterResource(R.drawable.ic_fg), null, Modifier.requiredSize(150.dp))
        }
        Spacer(Modifier.height(18.dp))
        Wordmark(big = true)
        Text("Ta sauvegarde Instagram, comme dans l'app. Sans compte, sans mot de passe, sans Internet.", Modifier.padding(vertical = 14.dp),
            MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Button(pick, Modifier.fillMaxWidth().height(if (LocalIg.current) 48.dp else 60.dp), shape = if (LocalIg.current) RoundedCornerShape(10.dp) else CircleShape) {
            Icon(Icons.Outlined.FolderZip, null); Spacer(Modifier.width(10.dp)); Text("Choisir le fichier .zip", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
        Text("Export en plusieurs parties ? Sélectionne tous les .zip en même temps.", Modifier.padding(top = 10.dp), MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        SkinPicker(vm)
        Spacer(Modifier.height(24.dp))
        Text("Obtenir ta sauvegarde", fontWeight = FontWeight.Bold)
        Text("Instagram › Paramètres › Espace Comptes › Vos informations et autorisations › Exporter vos informations. Choisis « Toutes les dates » et une qualité de média élevée. Les formats HTML et JSON fonctionnent.",
            Modifier.padding(top = 6.dp), MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun SkinPicker(vm: AppVm) {
    val options = listOf(Skin.INSTAGRAM to "Instagram", Skin.EXPRESSIVE to "Material 3 Expressive")
    if (LocalIg.current) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(3.dp)) {
        options.forEach { (s, l) ->
            val on = vm.skin == s
            Text(l, Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if (on) MaterialTheme.colorScheme.background else Color.Transparent)
                .clickable { vm.chooseSkin(s) }.padding(vertical = 10.dp), textAlign = TextAlign.Center, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, fontSize = 13.sp)
        }
    } else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, (s, l) ->
            ToggleButton(vm.skin == s, { vm.chooseSkin(s) }, Modifier.weight(if (i == 0) 1f else 1.6f),
                shapes = if (i == 0) ButtonGroupDefaults.connectedLeadingButtonShapes() else ButtonGroupDefaults.connectedTrailingButtonShapes()) { Text(l, maxLines = 1, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun ImportScreen(vm: AppVm) {
    val act = LocalActivity.current
    DisposableEffect(Unit) {
        act?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    BackHandler { }
    val p = vm.progress ?: return
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Wordmark(big = true)
        Spacer(Modifier.height(36.dp))
        if (LocalIg.current) {
            if (p.fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator({ p.fraction }, Modifier.fillMaxWidth())
        } else {
            LoadingIndicator(Modifier.size(96.dp)); Spacer(Modifier.height(24.dp))
            if (p.fraction == null) LinearWavyProgressIndicator(Modifier.fillMaxWidth()) else LinearWavyProgressIndicator({ p.fraction }, Modifier.fillMaxWidth())
        }
        Text(p.step, Modifier.padding(top = 20.dp), textAlign = TextAlign.Center)
        Text("Garde l'application ouverte. Le .zip pourra être supprimé à la fin.", Modifier.padding(top = 8.dp), MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
        TextButton(vm::cancelImport, Modifier.padding(top = 20.dp)) { Text("Annuler") }
    }
}

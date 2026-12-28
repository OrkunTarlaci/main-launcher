package io.github.orkuntarlaci.sade

import android.graphics.Color
import androidx.compose.runtime.LaunchedEffect
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

enum class Page(val title: String, val icon: ImageVector) {
    HOME("Ana ekran", Rounded.Home),
    DOCK("Alt Panel", Rounded.GridView),
    TOP("Üst Panel", Rounded.KeyboardArrowDown),
    LIST("Uygulama Listesi", Rounded.Apps),
    SEARCH("Ara", Rounded.Search),
    DESKTOP("Masaüstü", Rounded.Wallpaper),
    LOOK("Görünüm", Rounded.Palette),
    DOTS("Bildirimler", Rounded.Notifications),
    MENU("Uygulama Menüsü", Rounded.MoreVert),
    FOLDERS("Klasör", Rounded.Folder),
    GESTURES("Hareketler", Rounded.Gesture),
    MOTION("Davranış & Animasyonlar", Rounded.Smartphone),
    SIDE("Yan Panel", Rounded.VerticalSplit),
    UPDATE("Güncelleme", Rounded.SystemUpdate),
}

private val groups = listOf(
    "Ekran" to listOf(Page.HOME, Page.DOCK, Page.TOP, Page.LIST, Page.SEARCH, Page.DESKTOP),
    "Kişiselleştirme" to listOf(Page.LOOK, Page.DOTS, Page.MENU, Page.FOLDERS, Page.GESTURES, Page.MOTION),
    "Diğer" to listOf(Page.SIDE, Page.UPDATE),
)

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        asked = pageOf(intent)
        setContent { SadeTheme { SettingsRoot(asked) { asked = null } } }
    }

    // Ayarlar zaten açıkken istenen sayfaya geçilebilsin.
    private var asked by mutableStateOf<Page?>(null)
    private fun pageOf(intent: Intent) = intent.getStringExtra(EXTRA_PAGE)?.let { name -> Page.entries.find { it.name == name } }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        asked = pageOf(intent)
    }

    companion object { const val EXTRA_PAGE = "page" }
}

@Composable
private fun SettingsRoot(asked: Page?, shown: () -> Unit) {
    val context = LocalContext.current
    val s = LocalSettings.current
    var page by rememberSaveable { mutableStateOf<Page?>(null) }
    LaunchedEffect(asked) {
        if (asked != null) {
            page = asked
            shown()
        }
    }
    var isHome by rememberSaveable { mutableStateOf(true) }
    var contacts by rememberSaveable { mutableStateOf(true) }
    var dots by rememberSaveable { mutableStateOf(true) }
    // İzinler sistem ekranından verilir; geri dönünce uyarılar tazelensin.
    LifecycleResumeEffect(page) {
        isHome = context.isDefaultHome()
        contacts = context.canReadContacts()
        dots = DotsService.allowed(context)
        onPauseOrDispose { }
    }
    BackHandler(page != null) { page = null }

    Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
        Row(
            Modifier.fillMaxWidth().background(Ink.header).statusBarsPadding().heightIn(min = 64.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (page != null) IconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Geri", Modifier.padding(start = 6.dp)) { page = null }
            Label(page?.title ?: "Ayarlar", Modifier.padding(horizontal = if (page == null) 20.dp else 8.dp), size = 22, weight = FontWeight.Medium)
        }
        val current = page
        if (current != null) androidx.compose.runtime.key(current) {
            Column(Modifier.weight(1f).navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                PageContent(current)
            }
        } else Column(Modifier.weight(1f).navigationBarsPadding().verticalScroll(rememberScrollState())) {
            if (!isHome) ActionRow("Varsayılan launcher yap", "Ana ekran tuşu şu an başka bir launcher'ı açıyor") { context.openHomeSettings() }
            groups.forEach { (title, pages) ->
                Band(title)
                pages.filter { it != Page.DOTS || BuildConfig.DOTS }.forEach { p ->
                    val warn = p == Page.SEARCH && s.searchContacts && !contacts || p == Page.DOTS && s.dots && !dots ||
                        p == Page.SIDE && s.sideContacts && !contacts
                    Row(
                        Modifier.fillMaxWidth().clickable { page = p }.padding(horizontal = 20.dp).height(50.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Glyph(p.icon, null)
                        Label(p.title, Modifier.weight(1f).padding(start = 22.dp), size = 17)
                        if (p == Page.UPDATE) UpdateBadge()
                        if (warn) Glyph(Rounded.Warning, "İzin eksik", tint = Ink.warn, size = 24.dp)
                    }
                }
            }
            Box(Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 24.dp), Alignment.Center) { Label("Orkun Tarlacı tarafından geliştirildi", size = 13, color = Ink.soft) }
        }
    }
}

@Composable
private fun UpdateBadge() {
    val update by LocalContext.current.app.updater.flow.collectAsStateWithLifecycle()
    (update as? UpdateState.Available)?.let { Label("${it.release.tag} hazır", color = Ink.accent, size = 14) }
}

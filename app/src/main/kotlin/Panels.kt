package io.github.orkuntarlaci.sade

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

@Composable
fun AppListPanel(state: HomeState, all: List<AppEntry>, listen: () -> Unit) {
    val s = LocalSettings.current
    val groups = remember(all, s.hidden) { sections(all.filter { it.key !in s.hidden }) { it.label } }
    val starts = remember(groups) {
        var at = 0
        groups.map { (letter, list) -> (letter to at).also { at += list.size + 1 } }
    }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    var letter by remember { mutableStateOf<String?>(null) }
    // Kapanınca başa dön; bir sonraki açılış hep A'dan başlar.
    LaunchedEffect(state.panel, state.drag == null) { if (state.panel == null && state.drag == null) grid.scrollToItem(0) }

    Column(Modifier.fillMaxSize()) {
        SearchBar({ state.open(Panel.SEARCH) }, listen)
        Box(Modifier.weight(1f)) {
            LazyVerticalGrid(
                GridCells.Fixed(s.listColumns), Modifier.fillMaxSize(), grid,
                contentPadding = PaddingValues(start = 16.dp, end = if (s.listLetters) 28.dp else 16.dp, top = 8.dp, bottom = 16.dp),
            ) {
                groups.forEachIndexed { i, (name, list) ->
                    item("#$name", { GridItemSpan(maxLineSpan) }, "header") {
                        Column {
                            if (i > 0) Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(1.dp).background(Ink.line))
                            Label(name, Modifier.padding(start = 8.dp, top = 8.dp, bottom = 2.dp), size = 15, color = Ink.soft)
                        }
                    }
                    items(list, { it.key }, contentType = { "app" }) { Tile(state, Item.Single(it)) }
                }
            }
            if (s.listLetters && starts.isNotEmpty()) LetterStrip(
                starts.map { it.first }, letter, Modifier.align(Alignment.CenterEnd),
            ) { index ->
                letter = index?.let { starts[it].first }
                if (index != null) scope.launch { grid.scrollToItem(starts[index].second) }
            }
            letter?.let {
                Box(Modifier.align(Alignment.Center).size(88.dp).background(Ink.field, RoundedCornerShape(24.dp)), Alignment.Center) {
                    Label(it, size = 40)
                }
            }
        }
    }
}

@Composable
private fun LetterStrip(letters: List<String>, active: String?, modifier: Modifier, onLetter: (Int?) -> Unit) = Column(
    // Ekran okuyucu listeyi zaten başlıklarla geziyor; şerit yalnızca parmak için.
    modifier.clearAndSetSemantics {}.fillMaxHeight(0.86f).width(28.dp).pointerInput(letters) {
        awaitEachGesture {
            fun report(y: Float) = onLetter((y / size.height * letters.size).toInt().coerceIn(letters.indices))
            val down = awaitFirstDown()
            down.consume()
            report(down.position.y)
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                change.consume()
                report(change.position.y)
            }
            onLetter(null)
        }
    },
) {
    letters.forEach {
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            Label(it, size = 11, color = if (it == active) Ink.text else Ink.soft, lines = 1)
        }
    }
}

@Composable
fun FavoritesPanel(state: HomeState, all: List<AppEntry>) {
    val app = LocalContext.current.app
    val s = LocalSettings.current
    val usage by app.usage.flow.collectAsStateWithLifecycle()
    val top = remember(all, usage, s.hidden, s.favorites, s.favoriteColumns, s.favoriteRows) {
        val now = System.currentTimeMillis()
        val chosen = (s.dock.orEmpty() + s.side.orEmpty()).withIndex().associate { it.value to it.index }
        val pinned = s.favorites.withIndex().associate { it.value to it.index }
        all.filter { it.key !in s.hidden && it.packageName != app.packageName }
            // Önce sabitlenenler, sonra çok açılanlar. Henüz kullanım yoksa seçili uygulamalar öne gelir.
            .sortedWith(
                compareBy<AppEntry> { pinned[it.key] ?: Int.MAX_VALUE }.thenByDescending { usage[it.key].now(now) }
                    .thenBy { chosen[it.key] ?: Int.MAX_VALUE },
            )
            .take(s.favoriteColumns * s.favoriteRows).map { Item.Single(it) }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp), Alignment.Center) {
        val row = min(92.dp, maxHeight / s.favoriteRows)
        val slots = arranged(state, Zone.FAVORITES, Place.FAVORITES, top) { at, count ->
            gridIndex(state.zones[Zone.FAVORITES]!!.box(), at, s.favoriteColumns, count)
        }
        Column(Modifier.zone(state, Zone.FAVORITES)) {
            slots.chunked(s.favoriteColumns).forEach { line ->
                Row(Modifier.fillMaxWidth().height(row)) {
                    line.forEach { Box(Modifier.weight(1f)) { Tile(state, it, from = Place.FAVORITES) } }
                    repeat(s.favoriteColumns - line.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
fun SidePanel(state: HomeState, byKey: Map<String, AppEntry>, listen: () -> Unit) {
    val s = LocalSettings.current
    val widgets = LocalContext.current.app.widgets
    val revision by widgets.revision.collectAsStateWithLifecycle()
    val items = remember(s.side, s.folders, byKey, revision) { resolve(s.side.orEmpty(), byKey, s.folders, widgets::label) }
    val slots = arranged(state, Zone.SIDE, Place.SIDE, items) { at, count -> gridIndex(state.zones[Zone.SIDE]!!.box(), at, 4, count) }
    Column(Modifier.fillMaxSize()) {
        SearchBar({ state.open(Panel.SEARCH) }, listen)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Column(Modifier.padding(top = 56.dp, bottom = 12.dp).zone(state, Zone.SIDE)) {
                slots.chunked(4).forEach { line ->
                    Row(Modifier.fillMaxWidth()) {
                        line.forEach { Box(Modifier.weight(1f)) { Tile(state, it, from = Place.SIDE) } }
                        repeat(4 - line.size) { Box(Modifier.weight(1f)) }
                    }
                }
                if (items.isEmpty()) Label(
                    "Bir uygulamaya basılı tutup buraya ekleyebilirsin.",
                    Modifier.fillMaxWidth().padding(24.dp), color = Ink.soft, align = TextAlign.Center,
                )
            }
            if (s.sideContacts) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.line))
                FavoritePeople(state)
            }
        }
    }
}

@Composable
private fun FavoritePeople(state: HomeState) {
    val context = LocalContext.current
    val app = context.app
    var allowed by remember { mutableStateOf(context.canReadContacts()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val shown = state.panel == Panel.SIDE
    val people by produceState<List<Person>?>(null, shown, allowed) {
        allowed = context.canReadContacts()
        if (shown && allowed) value = app.contacts.favorites()
    }
    Glyph(Rounded.Person, "Favori kişiler", Modifier.padding(start = 12.dp, top = 14.dp))
    when {
        !allowed -> Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Label("Favori kişileri göstermek için kişi izni gerekiyor.", size = 16, align = TextAlign.Center)
            Button("İzin ver", Modifier.padding(top = 12.dp)) { ask.launch(Manifest.permission.READ_CONTACTS) }
        }
        people?.isEmpty() == true -> Label(
            "Gösterilecek favori kişi yok.", Modifier.fillMaxWidth().padding(24.dp), size = 18, align = TextAlign.Center,
        )
        else -> Column(Modifier.padding(vertical = 8.dp)) {
            people.orEmpty().chunked(4).forEach { line ->
                Row(Modifier.fillMaxWidth()) {
                    line.forEach { p ->
                        Column(
                            Modifier.weight(1f).clickable { app.contacts.open(p) }.padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Avatar(p, 48)
                            Label(p.name, Modifier.padding(horizontal = 4.dp, vertical = 5.dp), size = 12, lines = 1)
                        }
                    }
                    repeat(4 - line.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
fun Avatar(person: Person, size: Int) {
    val app = LocalContext.current.app
    val photo by produceState<ImageBitmap?>(null, person) { value = app.contacts.photo(person) }
    Box(Modifier.size(size.dp).clip(CircleShape).background(Ink.field), Alignment.Center) {
        photo?.let { Image(it, null, Modifier.fillMaxSize()) } ?: Label(person.name.take(1).uppercase(TR), size = size * 2 / 5)
    }
}

@Composable
fun Button(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) = Box(
    modifier.clip(RoundedCornerShape(12.dp)).background(Ink.field).clickable(enabled, onClick = onClick)
        .padding(horizontal = 20.dp, vertical = 14.dp),
    Alignment.Center,
) { Label(text, size = 15, weight = FontWeight.Medium, color = if (enabled) Ink.text else Ink.soft) }

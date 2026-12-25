package io.github.orkuntarlaci.sade

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun SearchPanel(state: HomeState, all: List<AppEntry>, listen: () -> Unit) {
    val app = LocalContext.current.app
    val s = LocalSettings.current
    val usage by app.usage.flow.collectAsStateWithLifecycle()
    val people by produceState(emptyList<Person>()) { if (s.searchContacts) value = app.contacts.all() }
    val query = state.query
    val found = remember(all, query, s.hidden, usage) {
        val now = System.currentTimeMillis()
        val score = { e: AppEntry -> usage[e.key].now(now) }
        // Gizli uygulamalar yalnızca tam adı yazılınca bulunur.
        if (query.isBlank()) all.filter { it.key !in s.hidden && score(it) > 0 }.sortedByDescending(score).take(8)
        else search(all, query, { it.label }, score).filter { it.key !in s.hidden || fold(it.label) == fold(query).trim() }.take(12)
    }
    val foundPeople = remember(people, query) { search(people, query, { it.name }).take(5) }

    fun web() {
        app.open(Intent(Intent.ACTION_VIEW, Uri.parse(s.webEngine.url + Uri.encode(query.trim()))), "Tarayıcı bulunamadı")
        state.close()
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 12.dp)
                .height(48.dp).clip(RoundedCornerShape(16.dp)).background(Ink.field),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(Rounded.Search, null, Modifier.padding(start = 14.dp, end = 10.dp))
            BasicTextField(
                query, { state.query = it }, Modifier.weight(1f).focusRequester(focus),
                textStyle = TextStyle(color = Ink.text, fontSize = 17.sp),
                cursorBrush = SolidColor(Ink.accent), singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    val first = found.firstOrNull()
                    when {
                        query.isBlank() -> Unit
                        first != null -> app.apps.launch(first)
                        foundPeople.isNotEmpty() -> app.contacts.open(foundPeople[0])
                        s.searchWeb -> web()
                    }
                }),
                decorationBox = { field ->
                    Box {
                        if (query.isEmpty()) Label("Ara", size = 17, color = Ink.soft)
                        field()
                    }
                },
            )
            if (query.isEmpty()) IconButton(Rounded.Mic, "Sesle ara", onClick = listen)
            else IconButton(Rounded.Close, "Temizle") { state.query = "" }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
            found.chunked(4).forEach { line ->
                Row(Modifier.fillMaxWidth()) {
                    line.forEach { Box(Modifier.weight(1f)) { Tile(state, Item.Single(it)) } }
                    repeat(4 - line.size) { Box(Modifier.weight(1f)) }
                }
            }
            foundPeople.forEach { p ->
                Row(
                    Modifier.fillMaxWidth().clickable { app.contacts.open(p) }.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(p, 40)
                    Label(p.name, Modifier.padding(start = 14.dp), size = 16, lines = 1)
                }
            }
            if (s.searchWeb && query.isNotBlank()) Row(
                Modifier.fillMaxWidth().clickable(onClick = ::web).padding(horizontal = 12.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(Rounded.Language, null, tint = Ink.soft)
                Label("Web'de ara: ${query.trim()}", Modifier.padding(start = 14.dp), size = 16, lines = 1)
            }
        }
    }
}

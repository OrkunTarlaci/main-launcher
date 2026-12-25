package io.github.orkuntarlaci.sade

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract.Contacts as C
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
data class Person(val uri: Uri, val name: String, val photo: String?)

fun Context.canReadContacts() = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

class Contacts(private val app: App) {
    suspend fun favorites() = query("${C.STARRED}=1")
    suspend fun all() = query(null)

    private suspend fun query(where: String?): List<Person> = withContext(Dispatchers.IO) {
        if (!app.canReadContacts()) return@withContext emptyList()
        runCatching {
            app.contentResolver.query(
                C.CONTENT_URI,
                arrayOf(C._ID, C.LOOKUP_KEY, C.DISPLAY_NAME_PRIMARY, C.PHOTO_THUMBNAIL_URI),
                where, null, "${C.SORT_KEY_PRIMARY} ASC",
            )?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val name = c.getString(2) ?: continue
                        add(Person(C.getLookupUri(c.getLong(0), c.getString(1)), name, c.getString(3)))
                    }
                }
            }
        }.getOrNull().orEmpty()
    }

    suspend fun photo(person: Person): ImageBitmap? = withContext(Dispatchers.IO) {
        person.photo?.let { uri ->
            runCatching {
                app.contentResolver.openInputStream(Uri.parse(uri))?.use(BitmapFactory::decodeStream)?.asImageBitmap()
            }.getOrNull()
        }
    }

    fun open(person: Person) = app.open(Intent(Intent.ACTION_VIEW, person.uri))
}

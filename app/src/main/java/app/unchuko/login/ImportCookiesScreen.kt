package app.unchuko.login

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.dao.SiteDao
import app.unchuko.data.entities.SignedInSite
import app.unchuko.data.vault.CookieVault
import app.unchuko.design.UnchukoTheme
import app.unchuko.engine.siteDisplayName
import app.unchuko.lock.LockController
import app.unchuko.lock.LockStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException

/** Upper bound on a cookies file we'll read (browser exports are typically well under 1 MB). */
private const val MAX_COOKIE_FILE_BYTES = 4 * 1024 * 1024

internal sealed interface ImportResult {
    /** [sites] saved out of [total] found in the file. */
    data class Imported(val sites: Int, val total: Int = sites) : ImportResult
    data object Unreadable : ImportResult
    data object VaultFailed : ImportResult
}

/**
 * "Import cookies file": opens the system picker (only once unlocked), splits the Netscape file by domain into
 * the encrypted vault (any domain the user's file contains) and records each as a signed-in site.
 * File contents are never logged or kept in plain text. [onDone] gets the snackbar message (null = cancelled);
 * the caller shows it from a scope that outlives this screen.
 */
@Composable
fun ImportCookiesScreen(onDone: (message: String?) -> Unit) {
    val context = LocalContext.current
    val vault = koinInject<CookieVault>()
    val sites = koinInject<SiteDao>()
    val lock = koinInject<LockController>()
    val scope = rememberCoroutineScope()
    val status by lock.status.collectAsStateWithLifecycle()
    var launched by rememberSaveable { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        lock.clearExternalActivity()
        if (uri == null) {
            onDone(null)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val result = try {
                withContext(Dispatchers.IO) { importFile(context.contentResolver, uri, vault, sites) }
            } catch (_: GeneralSecurityException) {
                ImportResult.VaultFailed
            } catch (_: ProviderException) {
                ImportResult.VaultFailed // Keystore errors surface as ProviderException on some devices
            }
            onDone(importMessage(result))
        }
    }

    // Never opens the picker behind the lock screen: waits until unlocked.
    LaunchedEffect(status) {
        if (!launched && status == LockStatus.Unlocked) {
            launched = true
            lock.expectExternalActivity()
            try {
                picker.launch(arrayOf("text/plain", "*/*"))
            } catch (_: ActivityNotFoundException) {
                lock.clearExternalActivity()
                onDone("No app can open files on this device")
            }
        }
    }
    Box(Modifier.fillMaxSize().background(UnchukoTheme.colors.bg))
}

private suspend fun importFile(resolver: ContentResolver, uri: Uri, vault: CookieVault, sites: SiteDao): ImportResult {
    val text = try {
        resolver.openInputStream(uri)?.use { input ->
            val bytes = input.readNBytesCompat(MAX_COOKIE_FILE_BYTES + 1)
            if (bytes.size > MAX_COOKIE_FILE_BYTES) return ImportResult.Unreadable
            String(bytes, Charsets.UTF_8).also { bytes.fill(0) }
        } ?: return ImportResult.Unreadable
    } catch (_: IOException) {
        return ImportResult.Unreadable
    } catch (_: SecurityException) {
        return ImportResult.Unreadable
    }
    val byDomain = CookieImporter.fromNetscapeFile(text)
    val now = System.currentTimeMillis()
    var saved = 0
    byDomain.forEach { (domain, lines) ->
        try {
            vault.put(domain, lines)
            sites.upsert(SignedInSite(domain, siteDisplayName(domain), now))
            saved++
        } catch (_: IOException) {
            // Disk/vault write failed for this site; keep going and report the partial count.
        }
    }
    if (saved == 0 && byDomain.isNotEmpty()) return ImportResult.VaultFailed
    return ImportResult.Imported(saved, byDomain.size)
}

internal fun importMessage(result: ImportResult): String = when (result) {
    ImportResult.VaultFailed -> "Couldn't save cookies"
    ImportResult.Unreadable -> "Couldn't read that file"
    is ImportResult.Imported -> when {
        result.sites < result.total -> "Imported cookies for ${result.sites} of ${result.total} sites"
        result.sites == 0 -> "No cookies found in that file"
        result.sites == 1 -> "Imported cookies for 1 site"
        else -> "Imported cookies for ${result.sites} sites"
    }
}

private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8 * 1024)
    while (out.size() < limit) {
        val n = read(buf, 0, minOf(buf.size, limit - out.size()))
        if (n < 0) break
        out.write(buf, 0, n)
    }
    buf.fill(0)
    return out.toByteArray()
}

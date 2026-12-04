package app.unchuko.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.unchuko.data.dao.SiteDao
import app.unchuko.data.entities.SignedInSite
import app.unchuko.data.vault.CookieVault
import app.unchuko.design.UnchukoTheme
import app.unchuko.design.components.UGroup
import app.unchuko.design.components.USeparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Sites with saved cookies; "Sign out" deletes the vault entry and the row. */
@Composable
fun SignedInSitesScreen(onBack: () -> Unit) {
    val dao = koinInject<SiteDao>()
    val vault = koinInject<CookieVault>()
    val scope = rememberCoroutineScope()
    val flow = remember(dao) { dao.observe() }
    val sites by flow.collectAsStateWithLifecycle(emptyList())
    val now = remember { System.currentTimeMillis() }

    SettingsSubScreen("Signed-in sites", onBack) {
        if (sites.isEmpty()) {
            Text(
                "No signed-in sites",
                style = UnchukoTheme.type.subhead,
                color = UnchukoTheme.colors.label2,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        } else {
            UGroup {
                sites.forEachIndexed { i, site ->
                    if (i > 0) USeparator()
                    SiteRow(site, now) {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                vault.remove(site.domain)
                                dao.delete(site.domain)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SiteRow(site: SignedInSite, now: Long, onSignOut: () -> Unit) {
    val colors = UnchukoTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(site.label, style = UnchukoTheme.type.body, color = colors.label)
            Text(signedInLabel(site.signedInAt, now), style = UnchukoTheme.type.footnote, color = colors.label2)
        }
        Text(
            "Sign out",
            style = UnchukoTheme.type.body,
            color = colors.danger,
            modifier = Modifier.clickable(onClick = onSignOut).padding(vertical = 6.dp),
        )
    }
}

/** "Signed in today" / "yesterday" / "3 days ago" / "on 4 Dec 2026". */
fun signedInLabel(atMs: Long, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val at = Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(at, today)
    return "Signed in " + when {
        days <= 0L -> "today"
        days == 1L -> "yesterday"
        days < 7L -> "$days days ago"
        else -> "on " + at.format(DateTimeFormatter.ofPattern("d MMM yyyy"))
    }
}

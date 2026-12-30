package com.messages.app.ui.settings

import com.messages.designsystem.GlassScaffold
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.rememberCoroutineScope
import com.messages.app.ui.common.showTransient
import com.messages.app.ui.common.AppTransientSnackbarHost
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Commit
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.messages.app.BuildConfig
import com.messages.app.R
import com.messages.app.update.AppUpdateManager
import com.messages.app.update.UpdateCheck
import com.messages.designsystem.groupCard
import kotlinx.coroutines.launch


data class LegalSection(
    val titleRes: Int,
    val bullets: List<Int>,
)

data class LegalDocumentModel(
    val lastUpdatedRes: Int,
    val summaryTitleRes: Int,
    val summaryBullets: List<Int>,
    val sections: List<LegalSection>,
)

private enum class LegalDoc(val titleRes: Int, val model: LegalDocumentModel) {
    PRIVACY(
        titleRes = R.string.about_privacy_policy,
        model = LegalDocumentModel(
            lastUpdatedRes = R.string.privacy_last_updated,
            summaryTitleRes = R.string.privacy_summary_box_title,
            summaryBullets = listOf(
                R.string.privacy_summary_bullet_1,
                R.string.privacy_summary_bullet_2,
                R.string.privacy_summary_bullet_3,
            ),
            sections = listOf(
                LegalSection(
                    titleRes = R.string.privacy_sec_1_title,
                    bullets = listOf(
                        R.string.privacy_sec_1_bullet_1,
                        R.string.privacy_sec_1_bullet_2,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.privacy_sec_2_title,
                    bullets = listOf(
                        R.string.privacy_sec_2_bullet_1,
                        R.string.privacy_sec_2_bullet_2,
                        R.string.privacy_sec_2_bullet_3,
                        R.string.privacy_sec_2_bullet_4,
                        R.string.privacy_sec_2_bullet_5,
                        R.string.privacy_sec_2_bullet_6,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.privacy_sec_3_title,
                    bullets = listOf(
                        R.string.privacy_sec_3_bullet_1,
                        R.string.privacy_sec_3_bullet_2,
                        R.string.privacy_sec_3_bullet_3,
                        R.string.privacy_sec_3_bullet_4,
                        R.string.privacy_sec_3_bullet_5,
                        R.string.privacy_sec_3_bullet_6,
                        R.string.privacy_sec_3_bullet_7,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.privacy_sec_4_title,
                    bullets = listOf(
                        R.string.privacy_sec_4_bullet_1,
                        R.string.privacy_sec_4_bullet_2,
                        R.string.privacy_sec_4_bullet_3,
                        R.string.privacy_sec_4_bullet_4,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.privacy_sec_5_title,
                    bullets = listOf(
                        R.string.privacy_sec_5_bullet_1,
                        R.string.privacy_sec_5_bullet_2,
                        R.string.privacy_sec_5_bullet_3,
                        R.string.privacy_sec_5_bullet_4,
                        R.string.privacy_sec_5_bullet_5,
                        R.string.privacy_sec_5_bullet_6,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.privacy_sec_6_title,
                    bullets = listOf(
                        R.string.privacy_sec_6_bullet_1,
                        R.string.privacy_sec_6_bullet_2,
                        R.string.privacy_sec_6_bullet_3,
                        R.string.privacy_sec_6_bullet_4,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.privacy_sec_7_title,
                    bullets = listOf(
                        R.string.privacy_sec_7_bullet_1,
                        R.string.privacy_sec_7_bullet_2,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.privacy_sec_8_title,
                    bullets = listOf(
                        R.string.privacy_sec_8_bullet_1,
                        R.string.privacy_sec_8_bullet_2,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.privacy_sec_9_title,
                    bullets = listOf(
                        R.string.privacy_sec_9_bullet_1,
                        R.string.privacy_sec_9_bullet_2,
                    ),
                ),
            ),
        ),
    ),
    TERMS(
        titleRes = R.string.about_terms,
        model = LegalDocumentModel(
            lastUpdatedRes = R.string.terms_last_updated,
            summaryTitleRes = R.string.terms_summary_box_title,
            summaryBullets = listOf(
                R.string.terms_summary_bullet_1,
                R.string.terms_summary_bullet_2,
                R.string.terms_summary_bullet_3,
            ),
            sections = listOf(
                LegalSection(
                    titleRes = R.string.terms_sec_1_title,
                    bullets = listOf(
                        R.string.terms_sec_1_bullet_1,
                        R.string.terms_sec_1_bullet_2,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.terms_sec_2_title,
                    bullets = listOf(
                        R.string.terms_sec_2_bullet_1,
                        R.string.terms_sec_2_bullet_2,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.terms_sec_3_title,
                    bullets = listOf(
                        R.string.terms_sec_3_bullet_1,
                        R.string.terms_sec_3_bullet_2,
                        R.string.terms_sec_3_bullet_3,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.terms_sec_4_title,
                    bullets = listOf(
                        R.string.terms_sec_4_bullet_1,
                        R.string.terms_sec_4_bullet_2,
                        R.string.terms_sec_4_bullet_3,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.terms_sec_5_title,
                    bullets = listOf(
                        R.string.terms_sec_5_bullet_1,
                        R.string.terms_sec_5_bullet_2,
                        R.string.terms_sec_5_bullet_3,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.terms_sec_6_title,
                    bullets = listOf(
                        R.string.terms_sec_6_bullet_1,
                        R.string.terms_sec_6_bullet_2,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.terms_sec_7_title,
                    bullets = listOf(
                        R.string.terms_sec_7_bullet_1,
                        R.string.terms_sec_7_bullet_2,
                        R.string.terms_sec_7_bullet_3,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.terms_sec_8_title,
                    bullets = listOf(
                        R.string.terms_sec_8_bullet_1,
                        R.string.terms_sec_8_bullet_2,
                    ),
                ),
                LegalSection(
                    titleRes = R.string.terms_sec_9_title,
                    bullets = listOf(
                        R.string.terms_sec_9_bullet_1,
                        R.string.terms_sec_9_bullet_2,
                    ),
                ),
            ),
        ),
    ),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    onBack: () -> Unit,
    onOpenUpdateSettings: () -> Unit = {},
    onOpenUpdateCheck: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var openDoc by remember { mutableStateOf<LegalDoc?>(null) }

    openDoc?.let { doc ->
        BackHandler { openDoc = null }
        LegalDocumentScreen(doc = doc, onBack = { openDoc = null })
        return
    }

    BackHandler { onBack() }

    var showNotices by remember { mutableStateOf(false) }
    if (showNotices) {
        val notices by androidx.compose.runtime.produceState("") {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                listOf("THIRD_PARTY_NOTICES.md", "NOTICE").joinToString("\n\n") { asset ->
                    try {
                        context.assets.open(asset).bufferedReader().use { it.readText() }
                    } catch (_: java.io.IOException) {
                        context.getString(R.string.about_notices_unavailable)
                    }
                }
            }
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showNotices = false },
            title = { Text(stringResource(R.string.about_licenses)) },
            text = { Text(notices, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { showNotices = false }) {
                    Text(stringResource(R.string.action_got_it))
                }
            },
        )
    }
    val open: (String) -> Unit = { url ->
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }
    val snackbarHostState = remember { SnackbarHostState() }

    GlassScaffold(
        snackbarHost = { AppTransientSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.about_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    com.messages.designsystem.LiquidGlassIconButton(
                        onClick = onBack,
                        modifier = Modifier.padding(start = 4.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                ),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding),
        ) {
            Spacer(Modifier.height(6.dp))
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                AppIdentityCard()
            }

            // ================= Updates Section =================
            SettingsGroupCard {
                AboutGlassRow(
                    icon = Icons.Outlined.SystemUpdate,
                    title = stringResource(R.string.update_system_update),
                    subtitle = stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                    onClick = onOpenUpdateSettings,
                )
                SettingsCardDivider()
                AboutGlassRow(
                    icon = Icons.Outlined.Refresh,
                    title = stringResource(R.string.about_check_updates),
                    subtitle = stringResource(R.string.about_check_updates_subtitle),
                    onClick = onOpenUpdateCheck,
                )

                // Clear downloaded APKs (if any)
                var cachedCount by remember { mutableIntStateOf(AppUpdateManager.listCachedApks(context).size) }
                var cachedBytes by remember { mutableLongStateOf(AppUpdateManager.cachedSizeBytes(context)) }

                if (cachedCount > 0) {
                    SettingsCardDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) {
                                val deleted = AppUpdateManager.clearCache(context)
                                cachedCount = AppUpdateManager.listCachedApks(context).size
                                cachedBytes = AppUpdateManager.cachedSizeBytes(context)
                                scope.launch {
                                    snackbarHostState.showTransient(
                                        context.resources.getQuantityString(R.plurals.update_cleared_toast, deleted, deleted)
                                    )
                                }
                            }
                            .defaultMinSize(minHeight = 56.dp)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SettingsIconTile(
                            icon = Icons.Outlined.DeleteOutline,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.width(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.update_clear_downloads),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                androidx.compose.ui.res.pluralStringResource(
                                    R.plurals.update_clear_downloads_subtitle,
                                    cachedCount,
                                    cachedCount,
                                    AppUpdateManager.formatBytes(cachedBytes),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // ================= Legal Section =================
            SettingsGroupCard {
                AboutGlassRow(
                    icon = Icons.Outlined.PrivacyTip,
                    title = stringResource(R.string.about_privacy_policy),
                    subtitle = null,
                    onClick = { openDoc = LegalDoc.PRIVACY },
                )
                SettingsCardDivider()
                AboutGlassRow(
                    icon = Icons.Outlined.Gavel,
                    title = stringResource(R.string.about_terms),
                    subtitle = null,
                    onClick = { openDoc = LegalDoc.TERMS },
                )
            }

            // ================= Source & Licenses =================
            SettingsGroupCard {
                if (UpdateCheck.SOURCE_LINKS_ENABLED) {
                    AboutGlassRow(
                        icon = Icons.Outlined.Code,
                        title = stringResource(R.string.about_view_source),
                        subtitle = stringResource(R.string.about_view_source_subtitle),
                        onClick = { open(UpdateCheck.REPO_URL) },
                        external = true,
                    )
                    SettingsCardDivider()
                    AboutGlassRow(
                        icon = Icons.Outlined.Commit,
                        title = stringResource(R.string.update_commits),
                        subtitle = stringResource(R.string.update_commits_subtitle),
                        onClick = { open(UpdateCheck.COMMITS_URL) },
                        external = true,
                    )
                    SettingsCardDivider()
                }
                AboutGlassRow(
                    icon = Icons.Outlined.Description,
                    title = stringResource(R.string.about_licenses),
                    subtitle = stringResource(R.string.about_licenses_subtitle),
                    onClick = { showNotices = true },
                    external = false,
                )
            }

            Spacer(Modifier.height(32.dp))
        }
    }
}

/** Modern Material 3 Expressive App Identity Card */
@Composable
private fun AppIdentityCard() {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.groupCard,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val isDark = com.messages.designsystem.LocalDarkTheme.current
            val bgRes = if (isDark) R.drawable.ic_launcher_background else R.drawable.ic_launcher_light_background
            Box(
                Modifier.size(80.dp).clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painterResource(bgRes),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
                Image(
                    painterResource(R.drawable.ic_launcher_foreground),
                    colorFilter = if (isDark) null else androidx.compose.ui.graphics.ColorFilter.tint(
                        com.messages.designsystem.DesignTokens.Light.FocusAccent,
                    ),
                    contentDescription = stringResource(R.string.about_icon_description),
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.about_tagline),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
    }
}

@Composable
private fun AboutGlassRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    external: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 56.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIconTile(
            icon = icon,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (external) {
            Spacer(Modifier.width(12.dp))
            Icon(
                Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = stringResource(R.string.accessibility_opens_in_browser),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Full-screen scrollable reader for one legal document with structured sections. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LegalDocumentScreen(doc: LegalDoc, onBack: () -> Unit) {
    val context = LocalContext.current
    val openUrl: (String) -> Unit = { url ->
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    GlassScaffold(
        topBar = {
            TopAppBar(
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                ),
                title = {
                    Text(
                        stringResource(doc.titleRes),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    com.messages.designsystem.LiquidGlassIconButton(
                        onClick = onBack,
                        modifier = Modifier.padding(start = 4.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Text(
                text = stringResource(doc.model.lastUpdatedRes),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(16.dp))

            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(doc.model.summaryTitleRes),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(Modifier.height(10.dp))
                    doc.model.summaryBullets.forEach { bulletRes ->
                        LegalBulletRow(bulletRes = bulletRes, onOpenUrl = openUrl)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            doc.model.sections.forEach { section ->
                Text(
                    text = stringResource(section.titleRes),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .padding(top = 16.dp, bottom = 8.dp)
                        .semantics { heading() },
                )
                section.bullets.forEach { bulletRes ->
                    LegalBulletRow(bulletRes = bulletRes, onOpenUrl = openUrl)
                }
            }

            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun LegalBulletRow(
    bulletRes: Int,
    onOpenUrl: (String) -> Unit,
) {
    val fullText = stringResource(bulletRes)
    val urlRegex = Regex("""https://[^\s<>"')\]]+""")
    val urlMatch = urlRegex.find(fullText)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = stringResource(R.string.legal_bullet_dot),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 8.dp),
        )
        if (urlMatch != null) {
            val url = urlMatch.value.trimEnd('.', ',', ';')
            val annotated = buildAnnotatedString {
                val start = urlMatch.range.first
                val end = urlMatch.range.last + 1
                append(fullText.substring(0, start))
                pushStringAnnotation(tag = "URL", annotation = url)
                withStyle(
                    SpanStyle(
                        color = MaterialTheme.colorScheme.onSurface,
                        textDecoration = TextDecoration.Underline,
                        fontWeight = FontWeight.SemiBold,
                    ),
                ) {
                    append(url)
                }
                pop()
                if (end < fullText.length) {
                    append(fullText.substring(end))
                }
            }
            ClickableText(
                text = annotated,
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                onClick = { offset ->
                    annotated.getStringAnnotations(tag = "URL", start = offset, end = offset)
                        .firstOrNull()?.let { annotation ->
                            onOpenUrl(annotation.item)
                        }
                },
                modifier = Modifier.weight(1f),
            )
        } else {
            Text(
                text = fullText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

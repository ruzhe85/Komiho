package eu.kanade.presentation.more.settings.screen.about

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.util.system.isPreviewBuildType
import eu.kanade.tachiyomi.util.system.openInBrowser
import kotlinx.serialization.Serializable
import nl.adaptivity.xmlutil.core.AndroidXmlReader
import nl.adaptivity.xmlutil.serialization.XML
import nl.adaptivity.xmlutil.serialization.XmlSerialName
import nl.adaptivity.xmlutil.serialization.XmlValue
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.i18n.MR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun WhatsNewDialog(onDismissRequest: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
        title = {
            Text(text = stringResource(MR.strings.whats_new))
        },
        text = {
            Column {
                val context = LocalContext.current
                val linkStyle = SpanStyle(
                    color = MaterialTheme.colorScheme.primary,
                    textDecoration = TextDecoration.Underline,
                )
                val changelog by produceState<List<DisplayChangelog>?>(initialValue = null) {
                    value = withIOContext {
                        XML.decodeFromReader<Changelog>(
                            AndroidXmlReader(
                                context.resources.openRawResource(
                                    if (isPreviewBuildType) R.raw.changelog_debug else R.raw.changelog_release,
                                ).bufferedReader(),
                            ),
                        ).toDisplayChangelog(
                            linkStyle = linkStyle,
                            onLinkClick = { context.openInBrowser(it) },
                        )
                    }
                }
                if (changelog != null) {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(changelog.orEmpty()) { changelog ->
                            Column(Modifier.fillMaxWidth()) {
                                Text(
                                    text = stringResource(SYMR.strings.changelog_version, changelog.version),
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                                ) {
                                    changelog.changelog.forEach {
                                        Text(text = it, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

data class DisplayChangelog(
    val version: String,
    val changelog: List<AnnotatedString>,
)

@Serializable
@XmlSerialName("changelog", "", "")
data class Changelog(
    val bulletedList: Boolean,
    val changelogs: List<ChangelogVersion>,
)

@Serializable
@XmlSerialName("changelogversion", "", "")
data class ChangelogVersion(
    val versionName: String,
    val changeDate: String,
    val text: List<ChangelogText>,
)

@Serializable
@XmlSerialName("changelogtext", "", "")
data class ChangelogText(
    @XmlValue(true) val value: String,
)

private const val bullet = "\u2022"

// [b]...[/b] bold, [label](https://...) Markdown link, or a bare https://... URL.
private val changelogTokenRegex = Regex(
    """\[b\]([\s\S]*?)\[/b\]|\[([^\]]+)\]\((https?://[^\s)]+)\)|(https?://[^\s\]<>"'）】]+)""",
)

// MihonSY: how many recent versions to show in the "what's new" dialog.
private const val MAX_CHANGELOG_VERSIONS = 4

fun Changelog.toDisplayChangelog(
    linkStyle: SpanStyle = SpanStyle(),
    onLinkClick: (String) -> Unit = {},
): List<DisplayChangelog> {
    val prefix = if (bulletedList) bullet + "\t\t" else ""
    // MihonSY: only show the most recent 4 versions in the "what's new" dialog.
    // changelogs are ordered newest-first in the XML, so take() keeps the latest ones.
    return changelogs.take(MAX_CHANGELOG_VERSIONS).map { version ->
        DisplayChangelog(
            version = version.versionName,
            changelog = version.text.map { changelogText ->
                buildAnnotatedString {
                    append(prefix)
                    appendChangelogRichText(changelogText.value, linkStyle, onLinkClick)
                }
            },
        )
    }
}

private fun AnnotatedString.Builder.appendChangelogRichText(
    text: String,
    linkStyle: SpanStyle,
    onLinkClick: (String) -> Unit,
    bold: Boolean = false,
) {
    var cursor = 0
    changelogTokenRegex.findAll(text).forEach { match ->
        if (match.range.first > cursor) {
            appendChangelogChunk(text.substring(cursor, match.range.first), bold, linkStyle, onLinkClick)
        }
        when {
            match.groupValues[1].isNotEmpty() -> {
                appendChangelogRichText(match.groupValues[1], linkStyle, onLinkClick, bold = true)
            }
            match.groupValues[3].isNotEmpty() -> {
                appendChangelogChunk(match.groupValues[2], bold, linkStyle, onLinkClick, url = match.groupValues[3])
            }
            else -> {
                val rawUrl = match.groupValues[4]
                val url = rawUrl.trimEnd('.', ',', ';', '!', '?', '。', '，', '；', '！', '？', ')', '）')
                if (url.isNotEmpty()) {
                    appendChangelogChunk(url, bold, linkStyle, onLinkClick, url = url)
                } else {
                    appendChangelogChunk(rawUrl, bold, linkStyle, onLinkClick)
                }
            }
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        appendChangelogChunk(text.substring(cursor), bold, linkStyle, onLinkClick)
    }
}

private fun AnnotatedString.Builder.appendChangelogChunk(
    text: String,
    bold: Boolean,
    linkStyle: SpanStyle,
    onLinkClick: (String) -> Unit,
    url: String? = null,
) {
    if (url != null) {
        val link = LinkAnnotation.Url(url, TextLinkStyles(style = linkStyle)) {
            onLinkClick((it as LinkAnnotation.Url).url)
        }
        withLink(link) {
            if (bold) {
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                append(text)
                pop()
            } else {
                append(text)
            }
        }
    } else if (bold) {
        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
        append(text)
        pop()
    } else {
        append(text)
    }
}

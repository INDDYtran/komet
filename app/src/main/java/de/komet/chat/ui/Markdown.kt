package de.komet.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Rendert die Antwort eines Sprachmodells als leichtgewichtiges Markdown.
 *
 * Unterstützt Codeblöcke (mit Kopierknopf), Überschriften, Aufzählungen, nummerierte
 * Listen, Zitate, Trennlinien, Tabellenzeilen (schlicht als Monospace) sowie inline
 * `**fett**`, `*kursiv*`, `` `code` `` und `[Text](https://…)`.
 *
 * Bewusst ohne fremde Bibliothek: ein Blockparser, ein Inline-Scanner, kein Regex mit
 * Backtracking. Während [streaming] wird ein noch offener Codeblock bis zum Textende
 * gerendert und ein Cursor angehängt.
 *
 * @param text der komplette Antworttext (darf wachsen, während das Modell schreibt)
 * @param streaming `true`, solange noch Tokens eintreffen
 */
@Composable
fun Markdown(
    text: String,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
) {
    val blocks = remember(text) { parseBlocks(text) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEachIndexed { index, block ->
            val cursor = streaming && index == blocks.lastIndex
            when (block) {
                is Block.Code -> {
                    CodeBlock(block)
                    if (cursor) CursorLine()
                }
                is Block.Heading -> HeadingBlock(block, cursor)
                is Block.Paragraph -> InlineText(block.text, cursor = cursor)
                is Block.Bullets -> BulletsBlock(block.items, cursor)
                is Block.Numbered -> NumberedBlock(block.items, cursor)
                is Block.Quote -> QuoteBlock(block.text, cursor)
                Block.Rule -> {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                            .height(1.dp)
                            .background(Komet.Line),
                    )
                    if (cursor) CursorLine()
                }
                is Block.Table -> {
                    TableBlock(block.rows)
                    if (cursor) CursorLine()
                }
            }
        }
        if (streaming && blocks.isEmpty()) CursorLine()
    }
}

// ---------------------------------------------------------------------------- Blöcke

private sealed interface Block {
    data class Code(val lang: String, val code: String) : Block
    data class Heading(val level: Int, val text: String) : Block
    data class Paragraph(val text: String) : Block
    data class Bullets(val items: List<String>) : Block
    data class Numbered(val items: List<Pair<String, String>>) : Block
    data class Quote(val text: String) : Block
    data class Table(val rows: List<String>) : Block
    data object Rule : Block
}

private val NUMBERED = Regex("""^(\d{1,3})[.)]\s+(.+)$""")

private fun isHeading(line: String): Boolean =
    line.startsWith("#") && line.takeWhile { it == '#' }.length in 1..6

private fun isBullet(line: String): Boolean =
    line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ")

private fun isTableRow(line: String): Boolean = line.length > 1 && line.startsWith("|")

private fun isTableSeparator(line: String): Boolean {
    val stripped = line.replace("|", "").replace(":", "").replace(" ", "")
    return stripped.isNotEmpty() && stripped.all { it == '-' }
}

private fun isRule(line: String): Boolean {
    val dense = line.replace(" ", "")
    if (dense.length < 3) return false
    val first = dense[0]
    if (first != '-' && first != '*' && first != '_') return false
    return dense.all { it == first }
}

/** Zeilen, die einen neuen Block beginnen – ein Absatz endet davor. */
private fun startsBlock(line: String): Boolean =
    line.isEmpty() ||
        line.startsWith("```") ||
        isHeading(line) ||
        line.startsWith(">") ||
        isBullet(line) ||
        isTableRow(line) ||
        isRule(line) ||
        NUMBERED.matches(line)

private fun parseBlocks(raw: String): List<Block> {
    if (raw.isBlank()) return emptyList()
    val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val out = mutableListOf<Block>()
    var i = 0

    while (i < lines.size) {
        val trimmed = lines[i].trim()

        if (trimmed.isEmpty()) {
            i++
            continue
        }

        // Codeblock: läuft bis zum schließenden Zaun oder bis zum Ende (streaming).
        if (trimmed.startsWith("```")) {
            val lang = trimmed.removePrefix("```").trim().take(24)
            val body = mutableListOf<String>()
            var j = i + 1
            var closed = false
            while (j < lines.size) {
                if (lines[j].trim().startsWith("```")) {
                    closed = true
                    break
                }
                body += lines[j]
                j++
            }
            out += Block.Code(lang, body.joinToString("\n").trimEnd())
            i = if (closed) j + 1 else lines.size
            continue
        }

        if (isRule(trimmed)) {
            out += Block.Rule
            i++
            continue
        }

        if (isHeading(trimmed)) {
            val level = trimmed.takeWhile { it == '#' }.length
            out += Block.Heading(minOf(level, 3), trimmed.drop(level).trim())
            i++
            continue
        }

        if (trimmed.startsWith(">")) {
            val quoted = mutableListOf<String>()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                quoted += lines[i].trim().removePrefix(">").trim()
                i++
            }
            out += Block.Quote(quoted.joinToString("\n").trim())
            continue
        }

        if (isTableRow(trimmed)) {
            val rows = mutableListOf<String>()
            while (i < lines.size) {
                val row = lines[i].trim()
                if (!isTableRow(row)) break
                if (!isTableSeparator(row)) rows += row
                i++
            }
            out += Block.Table(rows)
            continue
        }

        if (isBullet(trimmed)) {
            val items = mutableListOf<String>()
            while (i < lines.size && isBullet(lines[i].trim())) {
                items += lines[i].trim().drop(2).trim()
                i++
            }
            out += Block.Bullets(items)
            continue
        }

        val numberedStart = NUMBERED.find(trimmed)
        if (numberedStart != null) {
            val items = mutableListOf<Pair<String, String>>()
            while (i < lines.size) {
                val match = NUMBERED.find(lines[i].trim()) ?: break
                items += match.groupValues[1] to match.groupValues[2].trim()
                i++
            }
            out += Block.Numbered(items)
            continue
        }

        // Absatz: mindestens eine Zeile, dann bis zum nächsten Blockanfang.
        val paragraph = mutableListOf<String>()
        do {
            paragraph += lines[i].trim()
            i++
        } while (i < lines.size && !startsBlock(lines[i].trim()))
        out += Block.Paragraph(paragraph.joinToString("\n"))
    }
    return out
}

// ---------------------------------------------------------------------------- Rendering

@Composable
private fun InlineText(
    text: String,
    cursor: Boolean,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = Komet.Text,
    modifier: Modifier = Modifier,
) {
    val annotated = remember(text, cursor) { inlineFormat(text, cursor) }
    Text(text = annotated, style = style, color = color, modifier = modifier)
}

@Composable
private fun CursorLine() {
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = Komet.Accent)) { append("▌") }
        },
        style = MaterialTheme.typography.bodyLarge,
        color = Komet.Text,
    )
}

@Composable
private fun HeadingBlock(block: Block.Heading, cursor: Boolean) {
    val style = when (block.level) {
        1 -> MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp, lineHeight = 28.sp)
        2 -> MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp)
        else -> MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp)
    }
    InlineText(block.text, cursor = cursor, style = style)
}

@Composable
private fun BulletsBlock(items: List<String>, cursor: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEachIndexed { index, item ->
            Row(Modifier.fillMaxWidth()) {
                Text(
                    text = "•",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Komet.Accent,
                    modifier = Modifier.width(16.dp),
                )
                InlineText(
                    text = item,
                    cursor = cursor && index == items.lastIndex,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun NumberedBlock(items: List<Pair<String, String>>, cursor: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEachIndexed { index, (number, text) ->
            Row(Modifier.fillMaxWidth()) {
                Text(
                    text = "$number.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Komet.Muted,
                    modifier = Modifier.width(24.dp),
                )
                InlineText(
                    text = text,
                    cursor = cursor && index == items.lastIndex,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun QuoteBlock(text: String, cursor: Boolean) {
    Row(Modifier.height(IntrinsicSize.Min)) {
        Box(
            Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(Komet.Accent.copy(alpha = 0.6f)),
        )
        Spacer(Modifier.width(10.dp))
        InlineText(
            text = text,
            cursor = cursor,
            color = Komet.Muted,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TableBlock(rows: List<String>) {
    if (rows.isEmpty()) return
    Box(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
    ) {
        Text(
            text = rows.joinToString("\n"),
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = Komet.Muted,
        )
    }
}

@Composable
private fun CodeBlock(block: Block.Code) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(block.code) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Komet.Raised)
            .border(1.dp, Komet.Line, RoundedCornerShape(12.dp)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = block.lang.ifBlank { "Code" },
                style = MaterialTheme.typography.labelSmall,
                color = Komet.Muted,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (copied) "Kopiert" else "Kopieren",
                style = MaterialTheme.typography.labelSmall,
                color = if (copied) Komet.Accent else Komet.Muted,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        clipboard.setText(AnnotatedString(block.code))
                        copied = true
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            Text(
                text = block.code.ifEmpty { " " },
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = Komet.Text,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------- Inline

private val CODE_STYLE = SpanStyle(
    fontFamily = FontFamily.Monospace,
    background = Komet.Raised,
    color = Komet.Accent,
)

private val BOLD_STYLE = SpanStyle(fontWeight = FontWeight.Bold)
private val ITALIC_STYLE = SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)

private fun isHttp(url: String): Boolean =
    url.startsWith("http://") || url.startsWith("https://")

/** Nur am Wortanfang als Kursiv-Marker werten, damit `snake_case` heil bleibt. */
private fun isWordStart(text: String, index: Int): Boolean =
    index == 0 || !text[index - 1].isLetterOrDigit()

/**
 * Findet den schließenden Marker. Verlangt Inhalt (kein Leerraum direkt nach dem
 * öffnenden und vor dem schließenden Zeichen), damit `2 * 3 * 4` Text bleibt.
 */
private fun findEmphasis(text: String, marker: Char, from: Int): Int {
    if (from >= text.length || text[from].isWhitespace()) return -1
    var i = from
    while (i < text.length) {
        if (text[i] == marker && i > from && !text[i - 1].isWhitespace()) return i
        i++
    }
    return -1
}

private fun inlineFormat(text: String, cursor: Boolean): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        val char = text[i]
        when {
            char == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(CODE_STYLE) { append(text.substring(i + 1, end)) }
                    i = end + 1
                } else {
                    append(char)
                    i++
                }
            }

            char == '*' && text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    withStyle(BOLD_STYLE) { append(text.substring(i + 2, end)) }
                    i = end + 2
                } else {
                    append(char)
                    i++
                }
            }

            char == '*' || (char == '_' && isWordStart(text, i)) -> {
                val end = findEmphasis(text, char, i + 1)
                if (end > i + 1) {
                    withStyle(ITALIC_STYLE) { append(text.substring(i + 1, end)) }
                    i = end + 1
                } else {
                    append(char)
                    i++
                }
            }

            char == '[' -> {
                val labelEnd = text.indexOf(']', i + 1)
                val urlEnd = if (
                    labelEnd > i + 1 &&
                    labelEnd + 1 < text.length &&
                    text[labelEnd + 1] == '('
                ) {
                    text.indexOf(')', labelEnd + 2)
                } else {
                    -1
                }
                val url = if (urlEnd > labelEnd + 1) text.substring(labelEnd + 2, urlEnd) else ""
                if (urlEnd > labelEnd + 1 && isHttp(url)) {
                    withLink(
                        LinkAnnotation.Url(
                            url = url,
                            styles = TextLinkStyles(
                                SpanStyle(
                                    color = Komet.Accent,
                                    textDecoration = TextDecoration.Underline,
                                ),
                            ),
                        ),
                    ) {
                        append(text.substring(i + 1, labelEnd))
                    }
                    i = urlEnd + 1
                } else {
                    append(char)
                    i++
                }
            }

            else -> {
                append(char)
                i++
            }
        }
    }
    if (cursor) {
        withStyle(SpanStyle(color = Komet.Accent)) { append("▌") }
    }
}

package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

private sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class ListItem(val marker: String, val text: String, val indent: Int) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class Code(val text: String) : MarkdownBlock
    data object Rule : MarkdownBlock
}

private val HeadingRegex = Regex("^(#{1,6})\\s+(.*?)\\s*#*\\s*$")
private val RuleRegex = Regex("^\\s*([-*_])\\1{2,}\\s*$")
private val QuoteRegex = Regex("^\\s*>\\s?(.*)$")
private val ListRegex = Regex("^(\\s*)([-*+]|\\d+[.)])\\s+(.*)$")

private fun parseMarkdown(source: String): List<MarkdownBlock> {
    val lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val blocks = ArrayList<MarkdownBlock>()
    val paragraph = ArrayList<String>()
    val code = ArrayList<String>()
    var inCode = false

    fun flushParagraph() {
        if (paragraph.isNotEmpty()) {
            blocks.add(MarkdownBlock.Paragraph(paragraph.joinToString(" ")))
            paragraph.clear()
        }
    }

    fun flushCode() {
        if (code.isNotEmpty()) {
            blocks.add(MarkdownBlock.Code(code.joinToString("\n")))
            code.clear()
        }
    }

    for (rawLine in lines) {
        val line = rawLine.trimEnd()
        if (line.trimStart().startsWith("```")) {
            if (inCode) {
                flushCode()
                inCode = false
            } else {
                flushParagraph()
                inCode = true
            }
            continue
        }
        if (inCode) {
            code.add(line)
            continue
        }
        if (line.isBlank()) {
            flushParagraph()
            continue
        }
        val heading = HeadingRegex.matchEntire(line)
        if (heading != null) {
            flushParagraph()
            blocks.add(MarkdownBlock.Heading(heading.groupValues[1].length, heading.groupValues[2].trim()))
            continue
        }
        if (RuleRegex.matches(line)) {
            flushParagraph()
            blocks.add(MarkdownBlock.Rule)
            continue
        }
        val quote = QuoteRegex.matchEntire(line)
        if (quote != null) {
            flushParagraph()
            blocks.add(MarkdownBlock.Quote(quote.groupValues[1]))
            continue
        }
        val list = ListRegex.matchEntire(line)
        if (list != null) {
            flushParagraph()
            val indent = list.groupValues[1].length / 2
            val rawMarker = list.groupValues[2]
            val marker = if (rawMarker.first().isDigit()) rawMarker else "•"
            blocks.add(MarkdownBlock.ListItem(marker, list.groupValues[3], indent))
            continue
        }
        paragraph.add(line.trim())
    }
    if (inCode) flushCode()
    flushParagraph()
    return blocks
}

@Composable
internal fun MarkdownContent(markdown: String, modifier: Modifier = Modifier) {
    val blocks = remember(markdown) { parseMarkdown(markdown) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge
                        2 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.titleSmall
                    }
                    Text(
                        text = inlineMarkdown(block.text),
                        color = Palette.Text,
                        style = style,
                    )
                }

                is MarkdownBlock.Paragraph -> Text(
                    text = inlineMarkdown(block.text),
                    color = Palette.Secondary,
                    style = MaterialTheme.typography.bodyMedium,
                )

                is MarkdownBlock.ListItem -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = (block.indent.coerceAtMost(4) * 14).dp),
                ) {
                    Text(
                        text = block.marker,
                        color = Palette.Secondary,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.widthIn(min = 20.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = inlineMarkdown(block.text),
                        color = Palette.Secondary,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                }

                is MarkdownBlock.Quote -> Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                ) {
                    Box(
                        Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(Palette.HairlineStrong),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = inlineMarkdown(block.text),
                        color = Palette.Muted,
                        style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                        modifier = Modifier.weight(1f),
                    )
                }

                is MarkdownBlock.Code -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Palette.Card)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = block.text,
                        color = Palette.Text,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }

                MarkdownBlock.Rule -> Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Palette.Hairline),
                )
            }
        }
    }
}

private fun inlineMarkdown(text: String): AnnotatedString = buildAnnotatedString { appendInline(text) }

private fun AnnotatedString.Builder.appendInline(text: String) {
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '\\' && i + 1 < text.length) {
            append(text[i + 1])
            i += 2
            continue
        }
        if (c == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i) {
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = Palette.AccentHigh)) {
                    append(text.substring(i + 1, end))
                }
                i = end + 1
                continue
            }
        }
        if (c == '!' && i + 1 < text.length && text[i + 1] == '[') {
            val close = text.indexOf(']', i + 2)
            if (close > i) {
                withStyle(SpanStyle(color = Palette.Secondary)) {
                    append(text.substring(i + 2, close))
                }
                i = close + 1
                if (i < text.length && text[i] == '(') {
                    val parenEnd = text.indexOf(')', i + 1)
                    if (parenEnd > i) i = parenEnd + 1
                }
                continue
            }
        }
        if (c == '[') {
            val close = text.indexOf(']', i + 1)
            if (close > i && close + 1 < text.length && text[close + 1] == '(') {
                val parenEnd = text.indexOf(')', close + 2)
                if (parenEnd > close) {
                    withStyle(
                        SpanStyle(
                            color = Palette.AccentHigh,
                            textDecoration = TextDecoration.Underline,
                        )
                    ) {
                        appendInline(text.substring(i + 1, close))
                    }
                    i = parenEnd + 1
                    continue
                }
            }
        }
        if (c == '*' || c == '_') {
            val boundaryOk = c != '_' || i == 0 || !text[i - 1].isLetterOrDigit()
            if (boundaryOk) {
                val marker = if (i + 2 < text.length && text[i + 1] == c && text[i + 2] == c) {
                    "$c$c$c"
                } else if (i + 1 < text.length && text[i + 1] == c) {
                    "$c$c"
                } else {
                    "$c"
                }
                val contentStart = i + marker.length
                val end = findClosingMarker(text, marker, contentStart, c)
                if (end > contentStart) {
                    val style = SpanStyle(
                        fontWeight = if (marker.length >= 2) FontWeight.SemiBold else null,
                        fontStyle = if (marker.length == 1 || marker.length == 3) FontStyle.Italic else null,
                    )
                    withStyle(style) { appendInline(text.substring(contentStart, end)) }
                    i = end + marker.length
                    continue
                }
            }
        }
        if (c == '~' && i + 1 < text.length && text[i + 1] == '~') {
            val end = text.indexOf("~~", i + 2)
            if (end > i + 1) {
                withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                    appendInline(text.substring(i + 2, end))
                }
                i = end + 2
                continue
            }
        }
        if (c == 'h' && (text.startsWith("http://", i) || text.startsWith("https://", i))) {
            var j = i
            while (j < text.length && !text[j].isWhitespace() && text[j] !in ")]>") j++
            val raw = text.substring(i, j)
            val trimmed = raw.trimEnd('.', ',', ';', ':')
            withStyle(
                SpanStyle(
                    color = Palette.AccentHigh,
                    textDecoration = TextDecoration.Underline,
                )
            ) {
                append(trimmed)
            }
            i += trimmed.length
            continue
        }
        append(c)
        i++
    }
}

private fun findClosingMarker(text: String, marker: String, from: Int, char: Char): Int {
    var index = from
    while (true) {
        val found = text.indexOf(marker, index)
        if (found < 0) return -1
        val after = found + marker.length
        val validClose = when {
            char != '_' -> true
            marker.length == 1 -> after >= text.length || !text[after].isLetterOrDigit()
            else -> true
        }
        if (validClose) return found
        index = found + marker.length
    }
}
